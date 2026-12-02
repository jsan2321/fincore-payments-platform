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

  # Remote state with S3 native lockfile (uncomment after running scripts/bootstrap-tf-state.sh):
  # backend "s3" {
  #   bucket       = "<tfstate-bucket-name>"
  #   key          = "ephemeral/terraform.tfstate"
  #   region       = "us-east-1"
  #   encrypt      = true
  #   use_lockfile = true
  # }
}
