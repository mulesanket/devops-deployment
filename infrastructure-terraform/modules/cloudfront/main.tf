# ########################################
# # CloudFront Module - Frontend CDN + API route
# ########################################

locals {
  api_enabled   = var.api_alb_name != null
  api_origin_id = "ALB-api"
}

resource "aws_cloudfront_distribution" "frontend_distribution" {
  enabled             = true
  comment             = "${var.project_name}-${var.environment}-frontend-distribution"
  default_root_object = "index.html"

  origin {
    domain_name              = var.s3_bucket_regional_domain_name
    origin_id                = "S3-${var.s3_bucket_id}"
    origin_access_control_id = aws_cloudfront_origin_access_control.frontend_oac.id
  }

  dynamic "origin" {
    for_each = local.api_enabled ? [1] : []
    content {
      domain_name = data.aws_lb.api[0].dns_name
      origin_id   = local.api_origin_id

      vpc_origin_config {
        vpc_origin_id = aws_cloudfront_vpc_origin.api[0].id
      }
    }
  }

  default_cache_behavior {
    target_origin_id       = "S3-${var.s3_bucket_id}"
    viewer_protocol_policy = "redirect-to-https"
    compress               = true

    allowed_methods = ["GET", "HEAD", "OPTIONS"]
    cached_methods  = ["GET", "HEAD"]

    forwarded_values {
      query_string = false

      cookies {
        forward = "none"
      }
    }

    function_association {
      event_type   = "viewer-request"
      function_arn = aws_cloudfront_function.spa_rewrite.arn
    }
  }

  # API responses are per-user, so they are never cached. The viewer's Host header
  # is not forwarded; Authorization and query strings are.
  dynamic "ordered_cache_behavior" {
    for_each = local.api_enabled ? [1] : []
    content {
      path_pattern             = "/api/*"
      target_origin_id         = local.api_origin_id
      viewer_protocol_policy   = "https-only"
      compress                 = true
      allowed_methods          = ["GET", "HEAD", "OPTIONS", "PUT", "POST", "PATCH", "DELETE"]
      cached_methods           = ["GET", "HEAD"]
      cache_policy_id          = data.aws_cloudfront_cache_policy.disabled.id
      origin_request_policy_id = data.aws_cloudfront_origin_request_policy.all_viewer_except_host.id
    }
  }

  restrictions {
    geo_restriction {
      restriction_type = "none"
    }
  }

  viewer_certificate {
    cloudfront_default_certificate = true
  }

  price_class = var.price_class

  tags = {
    Name        = "${var.project_name}-frontend-cloudfront-distribution"
    Environment = var.environment
  }
}

# Serves index.html for app routes such as /orders/5. This replaces the old 403/404
# error pages, which applied to every origin and turned API errors into "200 index.html".
resource "aws_cloudfront_function" "spa_rewrite" {
  name    = "${var.project_name}-${var.environment}-spa-rewrite"
  runtime = "cloudfront-js-2.0"
  publish = true
  code    = <<-EOT
    function handler(event) {
      var request = event.request;
      var lastSegment = request.uri.split('/').pop();
      if (!lastSegment.includes('.')) {
        request.uri = '/index.html';
      }
      return request;
    }
  EOT
}

# Cloudfront OAC (Origin Access Control)
resource "aws_cloudfront_origin_access_control" "frontend_oac" {
  name                              = "${var.project_name}-${var.environment}-frontend-oac"
  description                       = "OAC for frontend S3 bucket"
  origin_access_control_origin_type = "s3"
  signing_behavior                  = "always"
  signing_protocol                  = "sigv4"
}

# ---- API route: CloudFront -> VPC origin -> internal ALB ----

data "aws_cloudfront_cache_policy" "disabled" {
  name = "Managed-CachingDisabled"
}

data "aws_cloudfront_origin_request_policy" "all_viewer_except_host" {
  name = "Managed-AllViewerExceptHostHeader"
}

# Created by the AWS Load Balancer Controller from the Ingresses, not by Terraform.
data "aws_lb" "api" {
  count = local.api_enabled ? 1 : 0
  name  = var.api_alb_name
}

resource "aws_cloudfront_vpc_origin" "api" {
  count = local.api_enabled ? 1 : 0

  vpc_origin_endpoint_config {
    name       = "${var.project_name}-${var.environment}-api"
    arn        = data.aws_lb.api[0].arn
    http_port  = 80
    https_port = 443
    # Plain HTTP here never leaves the private path between CloudFront and the VPC.
    origin_protocol_policy = "http-only"

    origin_ssl_protocols {
      items    = ["TLSv1.2"]
      quantity = 1
    }
  }
}
