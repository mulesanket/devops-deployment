# ShopEase deployment runbook

Deploys ShopEase to an empty AWS account: Terraform builds the infrastructure, External Secrets Operator (ESO) delivers generated passwords to EKS, and one CloudFront URL serves both the storefront and `/api/*`.

```
Browser ── HTTPS ──> CloudFront ──┬── /       ──> S3 (React app)
                                  └── /api/*  ──> VPC origin ──> internal ALB ──> EKS services ──> Aurora
auth-service ──> SNS ──> SQS ──> Lambda ──> SES (welcome email)
```

**State on December 24, 2026:** a read-only check of account `028872333925` found no EKS cluster, Aurora cluster, ECR repositories, ALB, CloudFront distribution or Terraform state bucket. Follow every step, in order.

## 0. Before you start

You need Git, Java 21, Maven, Docker with Buildx, Node.js 22.12+, AWS CLI v2, Terraform 1.10+, and `kubectl` for EKS 1.35. Run the commands in Bash from the repo root. Use the same AWS identity for Terraform and `kubectl`: the identity that creates the cluster becomes its administrator.

```bash
export AWS_REGION=ap-south-1
export CLUSTER=shopease-webapp-dev NS=shopease-webapp-development
export TF=infrastructure-terraform/environments/development K=deployment-kubernetes
aws sts get-caller-identity   # must show 028872333925
```

**Old credentials:** earlier commits contain a database password and a JWT key. Never use them again. Terraform now generates both.

**Optional local run:** `cp .env.example .env`, set the two values, then:

```bash
mvn -B -f application-backend/pom.xml clean package && docker compose up --build
(cd application-frontend && npm ci && npm run dev)   # second terminal; http://localhost:5173
```

## 1. Create the Terraform state bucket

The state contains the generated passwords, so keep the bucket private and limit who can read it.

```bash
BUCKET=my-webapp-tfstate-prod-028872333925
aws s3api create-bucket --bucket "$BUCKET" --region "$AWS_REGION" \
  --create-bucket-configuration LocationConstraint="$AWS_REGION"
aws s3api put-bucket-versioning --bucket "$BUCKET" --versioning-configuration Status=Enabled
aws s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
```

## 2. Release the old secret names

Four secrets from the previous environment are scheduled for deletion, and AWS won't let Terraform reuse a name until its secret is gone. List them:

```bash
aws secretsmanager list-secrets --include-planned-deletion \
  --query "SecretList[?starts_with(Name,'shopease/development/')].[Name,DeletedDate]" --output table
```

If they are still listed, delete them now. **This is permanent.** Their values belonged to a database that no longer exists.

```bash
for s in auth product cart order; do
  aws secretsmanager delete-secret --force-delete-without-recovery \
    --secret-id "shopease/development/$s-service"
done
```

## 3. Create the infrastructure

```bash
terraform -chdir=$TF init
terraform -chdir=$TF plan -out=dev.tfplan     # review: everything should be "create"
terraform -chdir=$TF apply dev.tfplan
```

Leave `enable_api_origin` at `false` for now, because the ALB doesn't exist yet. This step also installs ESO, metrics-server and the AWS Load Balancer Controller.

AWS emails a verification link to `ses_sender_email`; click it. While SES is in sandbox mode, each recipient address must be verified too.

```bash
aws eks update-kubeconfig --region "$AWS_REGION" --name "$CLUSTER"
kubectl get nodes
kubectl -n kube-system rollout status deploy/aws-load-balancer-controller
kubectl -n external-secrets get deploy
kubectl top nodes
```

**Checkpoint:** three nodes are `Ready`, the controllers are running and `kubectl top nodes` shows numbers.

## 4. Check the ConfigMaps

Non-secret settings are in each service's `configmap.yaml`. Compare them with the new infrastructure:

```bash
terraform -chdir=$TF output -raw database_endpoint; echo
terraform -chdir=$TF output -raw cloudfront_domain_name; echo
aws sns list-topics --query "Topics[?contains(TopicArn,'signup')].TopicArn" --output text
terraform -chdir=$TF output -raw auth_service_irsa_role_arn; echo
```

| Setting | File | Must match |
|---|---|---|
| `SPRING_DATASOURCE_URL` | all four | `jdbc:postgresql://<database_endpoint>:5432/shopease` |
| `APP_CORS_ALLOWED_ORIGINS` | all four | the CloudFront URL (replaces the `https://*.cloudfront.net` wildcard) |
| `AWS_SNS_TOPIC_ARN` | auth | the SNS topic |
| `eks.amazonaws.com/role-arn` | auth `service-account.yaml` | the auth IRSA role |

`APP_CART_SERVICE_URL` and `APP_PRODUCT_SERVICE_URL` are in-cluster addresses and need no change.

## 5. Build and push the images

```bash
mvn -B -f application-backend/pom.xml clean verify
export ECR=028872333925.dkr.ecr.$AWS_REGION.amazonaws.com
export TAG=$(git rev-parse --short HEAD)      # commit first, so the tag identifies the code
aws ecr get-login-password | docker login --username AWS --password-stdin "$ECR"
for s in auth product cart order; do
  docker buildx build --platform linux/amd64 --push \
    -f "application-backend/$s-service/Dockerfile" \
    -t "$ECR/shopease-webapp-development-$s-service:$TAG" application-backend || break
done
```

## 6. Sync the secrets

```bash
kubectl apply -f $K/base/namespace.yaml -f $K/base/priority-classes.yaml -f $K/base/cluster-secret-store.yaml
kubectl wait --for=condition=Ready clustersecretstore/aws-secrets-manager --timeout=120s
for s in auth product cart order; do
  kubectl apply -f $K/$s-service/service-account.yaml -f $K/$s-service/configmap.yaml \
    -f $K/$s-service/service.yaml -f $K/$s-service/external-secret.yaml || break
done
kubectl -n $NS wait --for=condition=Ready externalsecret --all --timeout=180s
```

**Checkpoint:** all four ExternalSecrets are `Ready`. There are no `secret.yaml` files any more; ESO creates the Kubernetes Secrets.

## 7. Deploy the services

```bash
for s in auth product cart order; do
  kubectl set image --local -f $K/$s-service/deployment.yaml \
    "$s-service-workload=$ECR/shopease-webapp-development-$s-service:$TAG" -o yaml | kubectl apply -f - || break
  kubectl -n $NS rollout status deploy/$s-service-deployment --timeout=10m || break
done
for s in auth product cart order; do
  kubectl apply -f $K/$s-service/pdb.yaml -f $K/$s-service/hpa.yaml -f $K/$s-service/ingress.yaml
done
kubectl -n $NS get pods,hpa,ingress
```

If a pod isn't ready, run `kubectl -n $NS logs deploy/<name>`. Readiness includes the database connection, so a wrong `SPRING_DATASOURCE_URL` shows up here.

**Checkpoint:** all four Ingresses show the same `internal-...elb.amazonaws.com` address. It isn't reachable from the internet; that is intended.

## 8. Connect CloudFront to the API

Wait until the ALB is active, then add `enable_api_origin = true` to `$TF/terraform.tfvars` and apply:

```bash
aws elbv2 wait load-balancer-available --names shopease-webapp-alb
terraform -chdir=$TF plan -out=dev.tfplan     # expect a VPC origin to add and the distribution to change
terraform -chdir=$TF apply dev.tfplan
```

## 9. Publish the storefront

```bash
(cd application-frontend && npm ci && npm run build)
aws s3 sync application-frontend/dist "s3://$(terraform -chdir=$TF output -raw frontend_bucket_id)" --delete
aws cloudfront create-invalidation --paths '/*' \
  --distribution-id "$(terraform -chdir=$TF output -raw frontend_distribution_id)"
```

## 10. Check it works

```bash
URL=$(terraform -chdir=$TF output -raw cloudfront_domain_name)
curl -s "$URL/api/categories"                                  # JSON
curl -s "$URL/api/products/search?keyword=watch"               # JSON
curl -s -o /dev/null -w '%{http_code}\n' "$URL/api/cart"       # 401
curl -s -o /dev/null -w '%{http_code}\n' "$URL/internal/stock/reserve"   # 200: the storefront page, not the API
```

In the browser: sign up, log in, add to cart, order, refresh the order page, then cancel and confirm the stock comes back. Check that the welcome email arrives. Signup still succeeds when the email fails; look for `Failed to publish signup event` in the auth logs, then the Lambda logs.

## Routine operations

**Release:** repeat step 5, then the first loop in step 7. Roll back with `kubectl -n $NS rollout undo deploy/<name>`.

**Rotate the database password.** Expect a short interruption: pods use the old password until they restart.

```bash
terraform -chdir=$TF apply -replace=random_password.db_master
kubectl -n $NS annotate externalsecret --all force-sync=$(date +%s) --overwrite
kubectl -n $NS get externalsecret             # wait for a fresh sync
kubectl -n $NS rollout restart deploy
```

Use `-replace=random_password.jwt_secret` for the JWT key. That logs every user out.

**Edit the catalogue:** product and category writes are off because the app has no admin role. Don't set `APP_CATALOG_WRITES_ENABLED=true` on a public deployment; anyone could then change prices.

**Tear down.** The order matters: CloudFront must release the ALB first, and the controller must delete the ALB before the cluster goes.

```bash
# 1. set enable_api_origin = false in terraform.tfvars
terraform -chdir=$TF apply
# 2. delete the Ingresses and wait for the ALB to go
kubectl -n $NS delete ingress --all
aws elbv2 wait load-balancers-deleted --names shopease-webapp-alb
# 3. this deletes the database without a final snapshot
terraform -chdir=$TF destroy
```

## Before real customers use it

- **Schema migrations:** services use Hibernate `ddl-auto=update`. Move to Flyway or Liquibase.
- **Database access:** all four services log in as the Aurora master user. Give each its own user.
- **Admin role:** needed before the catalogue can be managed through the API.
- **CI/CD:** the repo has no pipeline. Automate steps 5, 7 and 9.
- **SES:** request production access so any customer can receive email.
- **Protection:** add AWS WAF rate limits on `/api/auth/*`, alarms and central logs, and enable Aurora deletion protection and a final snapshot.
- **Domain:** add your own domain and certificate to CloudFront.
