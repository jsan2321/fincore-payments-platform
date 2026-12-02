terraform {
  required_version = ">= 1.10"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.80"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }

  # Partial S3 backend config; bucket/key/region/encrypt/use_lockfile are passed via -backend-config in CI/CD.
  backend "s3" {}
}
