# ShopEase deployment runbook

Deploys ShopEase to an empty AWS account: Terraform builds the infrastructure, External Secrets Operator (ESO) delivers generated passwords to EKS, and one CloudFront URL serves both the storefront and `/api/*`.

```
Browser ── HTTPS ──> CloudFront ──┬── /       ──> S3 (React app)
                                  └── /api/*  ──> VPC origin ──> internal ALB ──> EKS services ──> Aurora
auth-service ──> SNS ──> SQS ──> Lambda ──> SES (welcome email)
```

**State on December 24, 2026:** a read-only check of account `028872333925` found no EKS cluster, Aurora cluster, ECR repositories, ALB, CloudFront distribution or Terraform state bucket. Follow every step, in order.

## 0. Before you start

Use one Linux machine with Git, Java 21, Maven, Docker with Buildx, Node.js 22.12+, AWS CLI v2, Terraform 1.10+, and `kubectl` for EKS 1.35. It only builds and deploys; the app runs in AWS. An EC2 instance with 4 GB of memory and 25 GB of disk is enough.

Run the commands in Bash from the repo root. Use the same AWS identity for Terraform and `kubectl`: the identity that creates the cluster becomes its administrator.

```bash
export AWS_REGION=ap-south-1
export CLUSTER=shopease-webapp-dev NS=shopease-webapp-development
export TF=infrastructure-terraform/environments/development K=deployment-kubernetes
aws sts get-caller-identity   # must show 028872333925
```

**Old credentials:** earlier commits contain a database password and a JWT key. Never use them again. Terraform now generates both.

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

**Cost:** about $11 a day at December 2026 Mumbai prices, before traffic, storage and tax: Aurora at its minimum size $4.32, EKS $2.40, two nodes $2.15, the NAT gateway $1.46 and the ALB $0.57. Billing starts with this step and ends when you tear everything down.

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

**Checkpoint:** two nodes are `Ready`, the controllers are running and `kubectl top nodes` shows numbers.

## 4. Fill in the ConfigMaps

Each service reads its non-secret settings from its `configmap.yaml`. These commands fill in what Terraform just created: the database address and website URL for all four services, and the SNS topic and IAM role for auth-service.

```bash
DB=$(terraform -chdir=$TF output -raw database_endpoint)
SITE=$(terraform -chdir=$TF output -raw cloudfront_domain_name)
TOPIC=$(terraform -chdir=$TF output -raw signup_topic_arn)
ROLE=$(terraform -chdir=$TF output -raw auth_service_irsa_role_arn)

sed -i -E "s|(SPRING_DATASOURCE_URL: jdbc:postgresql://)[^:]+|\1${DB:?}|
           s|(APP_CORS_ALLOWED_ORIGINS: ).*|\1\"${SITE:?}\"|
           s|(AWS_SNS_TOPIC_ARN: ).*|\1${TOPIC:?}|" $K/*-service/configmap.yaml
sed -i -E "s|(eks.amazonaws.com/role-arn: ).*|\1${ROLE:?}|" $K/auth-service/service-account.yaml

git diff $K                # check the new values
git commit -m "Point the manifests at the new environment" $K
```

If a value is missing, the command stops with an error and changes nothing.

## 5. Build and push the images

```bash
mvn -B -f application-backend/pom.xml clean verify
export ECR=028872333925.dkr.ecr.$AWS_REGION.amazonaws.com
export TAG=$(git rev-parse --short HEAD)      # commit first, so the tag identifies the code
aws ecr get-login-password | docker login --username AWS --password-stdin "$ECR"
for s in auth product cart order; do
  repo=shopease-webapp-development-$s-service
  # ECR never overwrites a tag, so skip images that an interrupted run already pushed.
  if aws ecr describe-images --repository-name $repo --image-ids imageTag=$TAG >/dev/null 2>&1; then
    echo "$repo:$TAG is already in ECR"; continue
  fi
  docker buildx build --platform linux/amd64 --push \
    -f "application-backend/$s-service/Dockerfile" -t "$ECR/$repo:$TAG" application-backend || break
done
```

When all four images are in ECR, write their tag into the manifests:

```bash
sed -i -E "s|(shopease-webapp-development-[a-z]+-service:).*|\1${TAG:?}|" $K/*-service/deployment.yaml
git commit -m "Deploy $TAG" $K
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
  kubectl apply -f $K/$s-service/deployment.yaml || break
  kubectl -n $NS rollout status deploy/$s-service-deployment --timeout=10m || break
done
for s in auth product cart order; do
  kubectl apply -f $K/$s-service/pdb.yaml -f $K/$s-service/hpa.yaml -f $K/$s-service/ingress.yaml
done
kubectl -n $NS get pods,hpa,ingress
```

If a pod isn't ready, run `kubectl -n $NS logs deploy/<name>`. Readiness includes the database connection, so a wrong `SPRING_DATASOURCE_URL` shows up here.

**Checkpoint:** each service has two pods (it starts with one, then the HPA adds the second), and all four Ingresses show the same `internal-...elb.amazonaws.com` address. That address isn't reachable from the internet; this is intended.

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
WEB=$(terraform -chdir=$TF output -raw frontend_bucket_id)
aws s3 sync application-frontend/dist "s3://${WEB:?}" --exclude index.html --cache-control 'public,max-age=86400'
aws s3 cp application-frontend/dist/index.html "s3://${WEB:?}/" --cache-control no-cache
aws cloudfront create-invalidation --paths '/*' \
  --distribution-id "$(terraform -chdir=$TF output -raw frontend_distribution_id)"
```

`index.html` goes last and browsers always recheck it, so customers get the new version only once all its files are in place. Files from older versions stay in the bucket on purpose, because pages that are already open still use them.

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

**Release:** commit the change, repeat step 5, then run the first loop in step 7. If the storefront changed, repeat step 9 too.

**Roll back:** run `kubectl -n $NS rollout undo deploy/<name>`. Then put the old tag back in that service's `deployment.yaml`, or the next release will bring the bad version back.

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
- **Node scaling:** the HPAs add pods, but nothing adds nodes, so extra pods stay `Pending` under heavy load. Add Karpenter or Cluster Autoscaler.
- **NAT gateway:** there is only one, to save money. If its zone fails, all nodes lose internet access. Give each zone its own.
- **Kubernetes API access:** the EKS endpoint accepts connections from any IP address, although an AWS login is still required. Turn on private endpoint access for the nodes, then limit `cluster_api_cidrs` to your own addresses.
- **SES:** request production access so any customer can receive email.
- **Protection:** add AWS WAF rate limits on `/api/auth/*`, alarms and central logs, and enable Aurora deletion protection and a final snapshot.
- **Domain:** add your own domain and certificate to CloudFront.
