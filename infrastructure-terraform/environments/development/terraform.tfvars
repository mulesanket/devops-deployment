
project_name         = "shopease-webapp"
aws_region           = "ap-south-1"
environment          = "development"
eks_cluster_name     = "shopease-webapp-dev"
worker_instance_type = "t3.medium"
eks_version          = "1.35"
ses_sender_email     = "sanketsp60@gmail.com"
enable_api_origin    = true # needs the ALB, so set it back to false before deleting the Ingresses