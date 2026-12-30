# ShopEase deployment runbook

Deploys ShopEase to an empty AWS account: Terraform builds the infrastructure, External Secrets Operator (ESO) delivers generated passwords to EKS, Helm deploys the four services, and one CloudFront URL serves both the storefront and `/api/*`.

```
Browser ── HTTPS ──> CloudFront ──┬── /       ──> S3 (React app)
                                  └── /api/*  ──> VPC origin ──> internal ALB ──> EKS services ──> Aurora
auth-service ──> SNS ──> SQS ──> Lambda ──> SES (welcome email)
```

**State on December 30, 2026:** the development environment is live in account `028872333925` at https://d2yw04abxmqfcc.cloudfront.net. For a new release, go to [Routine operations](#routine-operations). To build an environment from nothing, follow every step, in order.

## 0. Before you start

Use one Linux machine with Git, Java 21, Maven, Docker with Buildx, Node.js 22.12+, AWS CLI v2, Terraform 1.10+, `kubectl` for EKS 1.35, and [Helm 4.3](https://helm.sh/docs/intro/install/). It only builds and deploys; the app runs in AWS. An EC2 instance with 4 GB of memory and 25 GB of disk is enough.

Run the commands in Bash from the repo root. Use the same AWS identity for Terraform and `kubectl`: the identity that creates the cluster becomes its administrator.

```bash
export AWS_REGION=ap-south-1
export CLUSTER=shopease-webapp-dev NS=shopease-webapp-development
export TF=infrastructure-terraform/environments/development K=deployment-kubernetes H=deployment-helm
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

## 4. Fill in the settings

All four services use one Helm chart, `$H/charts/shopease-service`, and each service is its own release. Two folders hold their values:

- `$H/services/`: what each service is, such as its port and API paths. This is the same in every environment.
- `$H/environments/development/`: what belongs to this environment, such as addresses and image tags. `common.yaml` is for all services.

The chart turns the settings under `config:` into a ConfigMap. These commands fill in what Terraform just created: the database address and website URL for all four services, and the SNS topic and IAM role for auth-service.

```bash
DB=$(terraform -chdir=$TF output -raw database_endpoint)
SITE=$(terraform -chdir=$TF output -raw cloudfront_domain_name)
TOPIC=$(terraform -chdir=$TF output -raw signup_topic_arn)
ROLE=$(terraform -chdir=$TF output -raw auth_service_irsa_role_arn)

sed -i -E "s|(SPRING_DATASOURCE_URL: jdbc:postgresql://)[^:]+|\1${DB:?}|
           s|(APP_CORS_ALLOWED_ORIGINS: ).*|\1${SITE:?}|
           s|(AWS_SNS_TOPIC_ARN: ).*|\1${TOPIC:?}|
           s|(eks.amazonaws.com/role-arn: ).*|\1${ROLE:?}|" $H/environments/development/*.yaml

git diff $H                # check the new values
git commit -m "Point the services at the new environment" $H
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

When all four images are in ECR, write their tag into the values files. Keep the quotes, because YAML reads some commits as numbers:

```bash
sed -i -E "s|^(  tag: ).*|\1\"${TAG:?}\"|" $H/environments/development/*-service.yaml
git commit -m "Deploy $TAG" $H
```

## 6. Create the shared cluster objects

The services share the namespace, the priority classes and the connection to AWS Secrets Manager, so these aren't part of the chart.

```bash
kubectl apply -f $K/base/namespace.yaml -f $K/base/priority-classes.yaml -f $K/base/cluster-secret-store.yaml
kubectl wait --for=condition=Ready clustersecretstore/aws-secrets-manager --timeout=120s
```

**Checkpoint:** the last command prints `condition met`, so ESO can read AWS Secrets Manager.

## 7. Deploy the services

```bash
for s in auth product cart order; do
  helm upgrade --install $s-service $H/charts/shopease-service -n $NS \
    -f $H/services/$s-service.yaml \
    -f $H/environments/development/common.yaml \
    -f $H/environments/development/$s-service.yaml \
    --description "commit $(git rev-parse --short HEAD)" \
    --rollback-on-failure --wait --timeout 10m || break
done
for s in auth product cart order; do helm test $s-service -n $NS || break; done
kubectl -n $NS get pods,hpa,ingress,externalsecret
```

The same loop installs, updates and repeats: a service whose files didn't change isn't restarted. If a release fails, Helm puts the previous one back, or removes the service if it was the first. To see why, run the command for that service without `--rollback-on-failure`. Then find the new pod with `kubectl -n $NS get pods` and read its log with `kubectl -n $NS logs <pod>`. Readiness includes the database connection, so a wrong `SPRING_DATASOURCE_URL` shows up here.

**Checkpoint:** every test ends with `Phase: Succeeded`, all four ExternalSecrets are `Ready`, and each service has two pods (it starts with one, then the HPA adds the second). All four Ingresses show the same `internal-...elb.amazonaws.com` address. That address isn't reachable from the internet; this is intended.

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

**Release:** commit the change, then repeat steps 5 and 7. If the storefront changed, repeat step 9 too.

**Change a setting:** edit it in `$H/environments/development/`, commit, then repeat step 7. Only the services that use it restart.

**Roll back:** pick the last good revision from the history, which shows the Git commit of each release. The rollback brings back its image and its settings.

```bash
helm history auth-service -n $NS
helm rollback auth-service <revision> -n $NS --wait --timeout 10m
```

Then undo the change in Git too, or the next release will bring the bad version back.

**Never use `kubectl apply` or `kubectl edit` on the four services.** Helm would no longer know what is running, and the next release can fail with a conflict. `kubectl rollout restart` is fine.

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
# 2. remove the services and wait for the ALB to go
helm uninstall auth-service product-service cart-service order-service -n $NS --wait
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
