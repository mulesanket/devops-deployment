
terraform {
  backend "s3" {
    bucket       = "my-webapp-tfstate-prod-028872333925"
    key          = "development/terraform.tfstate"
    region       = "ap-south-1"
    use_lockfile = true
    encrypt      = true
  }
}
