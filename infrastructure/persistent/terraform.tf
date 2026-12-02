terraform {
  required_version = ">= 1.10"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.80"
    }
  }

  # Remote state with S3 native lockfile (uncomment after running scripts/bootstrap-tf-state.sh):
  backend "s3" {
     bucket       = "fincore-tfstate-474668421198"
     key          = "persistent/terraform.tfstate"
     region       = "us-east-1"
     encrypt      = true
     use_lockfile = true
  }
}
