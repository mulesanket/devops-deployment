# ============================================================================
# Cluster controllers the application manifests depend on:
#   - metrics-server: CPU metrics for the HPAs
#   - AWS Load Balancer Controller: creates the ALB from the Ingresses
# (External Secrets Operator is in external-secrets.tf.)
# ============================================================================

resource "helm_release" "metrics_server" {
  name       = "metrics-server"
  repository = "https://kubernetes-sigs.github.io/metrics-server/"
  chart      = "metrics-server"
  version    = "3.13.1"
  namespace  = "kube-system"

  atomic  = true
  wait    = true
  timeout = 600

  depends_on = [module.eks]
}

# Official policy for this controller version. Update it together with the chart.
resource "aws_iam_policy" "load_balancer_controller" {
  name        = "${var.project_name}-${var.environment}-load-balancer-controller"
  description = "Permissions for the AWS Load Balancer Controller."
  policy      = file("${path.module}/policies/aws-load-balancer-controller-v3.8.0.json")
}

module "load_balancer_controller_irsa" {
  source = "../../modules/irsa"

  role_name            = "${var.project_name}-${var.environment}-lb-controller-irsa"
  oidc_provider_arn    = module.eks.oidc_provider_arn
  oidc_provider_url    = module.eks.oidc_provider_url
  namespace            = "kube-system"
  service_account_name = "aws-load-balancer-controller"
  policy_arns          = [aws_iam_policy.load_balancer_controller.arn]

  tags = {
    Component   = "aws-load-balancer-controller"
    Environment = var.environment
  }

  depends_on = [module.eks]
}

resource "helm_release" "load_balancer_controller" {
  name       = "aws-load-balancer-controller"
  repository = "https://aws.github.io/eks-charts"
  chart      = "aws-load-balancer-controller"
  version    = "3.8.0"
  namespace  = "kube-system"

  atomic  = true
  wait    = true
  timeout = 600

  set = [
    {
      name  = "clusterName"
      value = module.eks.eks_cluster_name
    },
    {
      name  = "region"
      value = var.aws_region
    },
    {
      name  = "vpcId"
      value = module.vpc.vpc_id
    },
    {
      name  = "serviceAccount.name"
      value = "aws-load-balancer-controller"
    },
    {
      name  = "serviceAccount.annotations.eks\\.amazonaws\\.com/role-arn"
      value = module.load_balancer_controller_irsa.role_arn
    },
    {
      # We only use Ingress. This webhook would otherwise intercept every Service creation.
      name  = "enableServiceMutatorWebhook"
      value = "false"
    },
  ]

  depends_on = [
    module.eks,
    module.load_balancer_controller_irsa,
    helm_release.external_secrets,
    helm_release.metrics_server,
  ]
}
