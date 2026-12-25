
output "frontend_bucket_id" {
  value = module.s3_frontend.frontend_bucket_id
}

output "frontend_distribution_id" {
  value = module.cloudfront.cloudfront_distribution_id
}

output "cloudfront_domain_name" {
  value = "https://${module.cloudfront.cloudfront_domain_name}"
}

# IRSA role ARNs - paste into K8s ServiceAccount annotations
output "auth_service_irsa_role_arn" {
  description = "IAM role ARN for auth-service. Annotate the K8s SA with eks.amazonaws.com/role-arn=<this>"
  value       = module.auth_service_irsa.role_arn
}

output "secrets_manager_arns" {
  description = "ARNs of AWS Secrets Manager secrets per service. Used by ESO IAM policy in Step 2."
  value = {
    auth_service    = module.auth_service_secret.arn
    product_service = module.product_service_secret.arn
    cart_service    = module.cart_service_secret.arn
    order_service   = module.order_service_secret.arn
  }
}

output "app_secrets_kms_key_arn" {
  description = "KMS CMK used to encrypt application secrets. ESO IAM role needs kms:Decrypt on this key."
  value       = module.app_secrets_kms.key_arn
}

output "external_secrets_irsa_role_arn" {
  description = "IAM role ARN for the External Secrets Operator. Annotate the ESO ServiceAccount with eks.amazonaws.com/role-arn=<this> in Step 4."
  value       = module.external_secrets_irsa.role_arn
}

output "database_endpoint" {
  description = "Aurora writer endpoint. Use it in SPRING_DATASOURCE_URL in the four ConfigMaps."
  value       = module.rds.cluster_endpoint
}

output "signup_topic_arn" {
  description = "SNS topic for signup events. Use it as AWS_SNS_TOPIC_ARN in the auth ConfigMap."
  value       = module.signup_sns.topic_arn
}
