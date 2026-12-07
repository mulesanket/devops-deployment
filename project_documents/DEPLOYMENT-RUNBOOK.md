# ShopEase deployment runbook

Goal: keep the existing S3/CloudFront frontend and make signup, login, product browsing, cart, checkout, order history, and welcome email work. Use the Ubuntu EC2 instance to build and administer the deployment. The existing managed EKS nodes run the application containers; Docker Compose is an optional rehearsal, not another production layer.

## What is already in place

Read-only checks on December 7, 2026 confirmed:

- The AWS CLI in the local session matched the repository account. Terraform validation passed and the remote state already tracks the frontend, VPC, EKS, Aurora, ECR, External Secrets Operator, and the signup messaging resources. This does not verify the Ubuntu instance's identity or what is healthy inside Kubernetes.
- `shopease-webapp-dev` in `ap-south-1` is active on Kubernetes `1.35`. Its `t3.medium` managed node group is active with a desired size of three. Aurora is available with database `shopease` on port `5432`; all four ECR repositories exist.
- The four image tags used by the checked-in Deployments are missing in ECR (`503e039` for auth; `1.1.0` for product, cart, and order). The regional ALB inventory was empty. The existing CloudFront distribution has only its S3 origin and no `/api/*` behavior.
- SES sending is enabled but the account is in the `ap-south-1` sandbox. Email testing requires a verified sender and verified recipient.

Do not create a second cluster or frontend distribution. Do not run a blanket `terraform apply`: review the plan for unexpected replacements, password changes, or frontend changes before applying any intended infrastructure change. `terraform validate` is not that review.

## 1. Connect the Ubuntu EC2 instance to the existing cluster

Install Git, Java 21, Maven, Docker with Buildx, AWS CLI v2, `kubectl` compatible with EKS `1.35`, and Helm. Use an EC2 IAM role or other approved short-lived credentials for ECR push and EKS access. Clone the repo and run the remaining commands from its root:

```bash
export AWS_REGION=ap-south-1
export CLUSTER=shopease-webapp-dev NS=shopease-webapp-development
aws sts get-caller-identity
aws eks update-kubeconfig --region "$AWS_REGION" --name "$CLUSTER"
kubectl config current-context
kubectl get nodes -L topology.kubernetes.io/zone
kubectl get deployment,svc,ingress -n "$NS"
kubectl -n kube-system get deploy
kubectl -n external-secrets get deploy
helm list -A
```

**Checkpoint:** the expected cluster is selected and the nodes are `Ready`. AWS authentication alone does not grant Kubernetes access. If `kubectl` returns `Unauthorized` or `Forbidden`, have the cluster administrator grant the EC2 role the required EKS access and Kubernetes permissions. If it times out, check the EKS API endpoint access settings and allowed source CIDRs.

## 2. Prepare runtime configuration before building

- **Aurora:** set `SPRING_DATASOURCE_URL` in all four ConfigMaps to `jdbc:postgresql://<aurora-writer-endpoint>:5432/shopease`. Auth uses the writer hostname but omits the database path; the other three currently reference an instance hostname. Get the live writer endpoint with the command below. Verify TCP `5432` from the application network (an approved diagnostic Pod or host in the VPC) and check the RDS security group if it fails. The apps currently use Hibernate `ddl-auto=update`; product also seeds catalog data. There is no separate checked-in migration job to run first.
- **Secrets:** use External Secrets Operator (ESO) and the existing AWS Secrets Manager entries. Auth, cart, and order must share a JWT signing key. Do not apply the checked-in `secret.yaml` samples alongside ESO. Plaintext credential material is checked in (including in Compose and Terraform inputs); rotate anything still active and remove the plaintext configuration. Coordinate DB credential rotation with Secrets Manager, and restart Deployments after secret changes because `envFrom` is read at startup. Rotating the JWT key invalidates existing tokens.
- **Auth and email:** compare `AWS_SNS_TOPIC_ARN` in the auth ConfigMap with the live topic and the auth ServiceAccount's IAM role with `terraform output -raw auth_service_irsa_role_arn` from the development Terraform directory. Auth uses AWS SDK web-identity credentials for that role. The auth POM declares SNS but not STS; verify `software.amazon.awssdk:sts` is on the runtime classpath and add it at the matching SDK version if absent. Fix this before building the image intended for the email flow.
- **Ingress and catalog:** add `/api/categories` as a `Prefix` path to product-service port `80` in [the product Ingress](../deployment-kubernetes/product-service/ingress.yaml). The frontend calls it, but the current rule only covers `/api/products`. The product and category controllers also expose unauthenticated write methods. Protect or disable those writes before making the API public; the storefront only needs read access to them.
- **Internal service access:** keep order-to-cart on the cluster Service URL, `http://cart-service.shopease-webapp-development.svc.cluster.local:80`. That call does not go through the public ALB.

```bash
aws rds describe-db-clusters \
  --db-cluster-identifier shopease-webapp-development-cluster \
  --query 'DBClusters[0].{Writer:Endpoint,Port:Port,Database:DatabaseName}' \
  --output table
```

## 3. Build all four backend images and push to ECR

Build the Maven reactor once. `shopease-common` is a library, not a fifth service. The Dockerfiles expect prebuilt JARs and use `application-backend/` as their shared build context. Build for `linux/amd64` because the EKS nodes are x86-64, even if the build machine is ARM.

```bash
set -o pipefail
mvn -B -f application-backend/pom.xml clean verify &&
  ACCOUNT_ID="$(aws sts get-caller-identity --query Account --output text)" &&
  TAG="$(git rev-parse --short HEAD)" &&
  ECR="${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com" &&
  aws ecr get-login-password --region "$AWS_REGION" |
    docker login --username AWS --password-stdin "$ECR"
```

After the build and ECR login succeed, run:

```bash
for service in auth-service product-service cart-service order-service; do
  image="$ECR/shopease-webapp-development-$service:$TAG"
  docker buildx build --platform linux/amd64 --push \
    -f "application-backend/$service/Dockerfile" -t "$image" application-backend || break
done
```

Use the SHA of the code you actually built. If the code includes uncommitted changes, use a unique dev tag or commit first. On retry, keep an existing tag only if it points to the exact build you want; use a new tag for changed content. **Checkpoint:** confirm all four repositories have the same intended tag before deploying. The auth manifest's `IMAGE_TAG_PLACEHOLDER` exists only in a comment, so a substitution on that text would not change the actual image.

```bash
for service in auth-service product-service cart-service order-service; do
  aws ecr describe-images --repository-name "shopease-webapp-development-$service" \
    --image-ids "imageTag=$TAG" --query 'imageDetails[0].imageDigest' \
    --output text || break
done
```

Optional: run a Compose smoke test on EC2 if you want to debug Docker separately. First update Compose to use the pushed images and a reachable dev database, and inject credentials from outside the repo. Its current short-name ECR images, old database address, and plaintext values make `docker compose up` unsuitable as-is. Compose does not test Kubernetes or publish `/api/*` on CloudFront.

## 4. Set up cluster controllers and sync secrets

1. Verify the Terraform-managed **External Secrets Operator** deployment and webhooks are healthy and its CRDs serve `external-secrets.io/v1beta1`, the API used by these manifests. Verify the operator's IAM role can read the application secrets and decrypt their KMS key. If ESO is missing or needs repair, reconcile the existing Terraform-managed release; don't install a competing copy.
2. Verify or install the **AWS Load Balancer Controller** using the [AWS Helm installation guide](https://docs.aws.amazon.com/eks/latest/userguide/lbc-helm.html). It isn't provisioned by the tracked Terraform configuration. Use the existing cluster OIDC provider, a dedicated IAM role and ServiceAccount, and the correct cluster, region, and VPC. Check that the `alb` IngressClass exists and that the public subnets are discoverable for this internet-facing ALB. The controller must be running before Ingress is applied.
3. Verify `kubectl top nodes` works. If it doesn't, check for Metrics Server and install or repair it before relying on HPA.

```bash
K=deployment-kubernetes
kubectl apply -f "$K/base/namespace.yaml" -f "$K/base/priority-classes.yaml"
kubectl apply -f "$K/base/cluster-secret-store.yaml"
kubectl wait --for=condition=Ready clustersecretstore/aws-secrets-manager --timeout=120s

for service in auth-service product-service cart-service order-service; do
  kubectl apply -f "$K/$service/service-account.yaml" \
    -f "$K/$service/configmap.yaml" -f "$K/$service/service.yaml" \
    -f "$K/$service/external-secret.yaml" || break
done
kubectl -n "$NS" wait --for=condition=Ready externalsecret --all --timeout=180s
```

**Checkpoint:** four ExternalSecrets report `Ready` and have created the named Kubernetes Secrets. Check names and status without printing secret values. Apply the files selectively; `kubectl apply -f` on the entire tree would also pick up the old Secret files and Jenkins scaffolding.

## 5. Deploy and verify the backend inside EKS

Start auth, product, and cart before order. Set the image when rendering the manifest; this works for the first apply and for subsequent releases:

```bash
set -o pipefail
for service in auth-service product-service cart-service order-service; do
  image="$ECR/shopease-webapp-development-$service:$TAG"
  kubectl set image --local -f "$K/$service/deployment.yaml" \
    "${service}-workload=$image" -o yaml | kubectl apply -f - || break
  kubectl -n "$NS" rollout status "deployment/${service}-deployment" --timeout=10m || break
done
kubectl -n "$NS" get pods,svc,endpointslices
```

**Checkpoint:** all four rollouts complete and each Service has ready endpoints. Port-forward Services or test from inside the cluster. Test actual product and category reads and signup/login with a disposable account, not just `/health`: the health handlers don't check DB operations. If a Pod fails, check events and container logs for image errors, missing Secrets, failed DB access, or insufficient node capacity before moving on.

Then apply each service's `pdb.yaml` and, once metrics are working, `hpa.yaml`. The EKS node group's `maxSize` is only a limit; it does not automatically add nodes for Pending Pods. Check available capacity or add node autoscaling before load testing the HPAs.

## 6. Route the existing public frontend to the backend

1. **ALB first.** Apply the four reviewed `ingress.yaml` files, including the category path and protection for catalog writes. Confirm they report the same ALB address and that the target groups show healthy Pod IPs. Check `/api/auth/health`, `/api/products/health`, `/api/cart/health`, and `/api/orders/health`, plus `/api/categories`. The checked-in Ingresses are HTTP-only. For the public login/checkout flow, configure HTTPS at the ALB with a regional ACM certificate and an origin hostname it covers (for example, `api-origin.<your-domain>` pointing to the ALB). Use that hostname as the CloudFront origin and verify its TLS. Do not send passwords or bearer tokens to the HTTP-only origin.
2. **Update the existing distribution in place.** Extend the [CloudFront Terraform module](../infrastructure-terraform/modules/cloudfront/main.tf) and [development frontend configuration](../infrastructure-terraform/environments/development/frontend.tf) with a second, HTTPS-only ALB origin and an ordered `/api/*` behavior. Keep the existing S3 origin, OAC, and default frontend behavior. For the API behavior use disabled caching, all HTTP methods (`GET`, `HEAD`, `OPTIONS`, `PUT`, `POST`, `PATCH`, `DELETE`), and an origin request policy that forwards `Authorization`, query strings, and headers needed by the app without forwarding the viewer `Host` (for example, `AllViewerExceptHostHeader`). Leave the origin path empty so `/api/...` reaches the ALB unchanged.
3. **Keep API errors as API errors.** The current distribution-wide `403`/`404` rules convert errors to `200` with `/index.html`. Replace them with an SPA navigation rewrite on the default S3 behavior only, for example a viewer-request CloudFront Function that rewrites frontend navigation paths but not asset URLs. Test direct navigation and refresh on `/orders` or `/products/<id>`. A failed API call should keep its real status and should never return the SPA.
4. **No frontend rebuild is required for routing** if the uploaded bundle was built with `VITE_API_BASE_URL=/api`, which is the checked-in production setting. If a build-time override was used, rebuild and upload `dist/` to the same bucket, then invalidate the updated frontend objects as needed.

If you don't own a domain for the ALB origin, consider an internal ALB with a [CloudFront VPC origin](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-vpc-origins.html) instead of a public ALB. That requires a different Ingress scheme and origin setup, but you can still keep the same CloudFront viewer URL. Choose the origin approach before applying the Ingresses.

**Checkpoint:** wait until the CloudFront change is deployed. On the existing HTTPS CloudFront URL, `/api/categories` and `/api/products/search?keyword=watch` return JSON, login works, a cart request with a valid token succeeds, and a protected request without a token remains rejected. This verifies routing, query parameters, bearer headers, and error handling.

## 7. Check the real workflows, then add CI/CD

- From the existing CloudFront site: browse categories, sign up, log in, add a product to the cart, place a test order, and reopen it in order history. Verify a refresh on a frontend route still loads the app.
- **Welcome email:** check signup logs for SNS publish, the SNS subscription to SQS, the Lambda event source mapping and logs, and the SES delivery. The app can complete signup even if SNS publication fails. SES is in sandbox; use verified identities for testing and request production access if arbitrary customers must receive email. The checked-in Lambda source hardcodes its sender while Terraform provides `SENDER_EMAIL`; align the code to use the verified configured sender before relying on it.
- **Jenkins last:** tracked files include namespace, service accounts, RBAC, cache PVCs, and gp3 StorageClass, but no runnable Jenkins controller installation or `Jenkinsfile`. To exercise CI/CD, set up the controller and agent identities, enable the EBS CSI driver with IAM permissions before provisioning the cache PVCs, and add jobs that reproduce the manual sequence: Maven tests, Docker build, ECR push with an immutable tag, deployment of that exact tag, rollout check, and smoke tests. Jenkins is not required for customers to use the app.

First milestone: an auth Deployment using a fresh ECR image can sign up and log in against Aurora from inside EKS. Second milestone: the same workflow and checkout work from the existing CloudFront URL. Third milestone: verified welcome email and a repeatable Jenkins release.
