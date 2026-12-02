variable "aws_region" {
  description = "AWS region for persistent FinCore infrastructure"
  type        = string
  default     = "us-east-1"
}

variable "budget_alert_emails" {
  description = "Email addresses to receive AWS Budget threshold alerts (50%, 80%, 100%)"
  type        = list(string)
  default     = []
}

variable "create_github_oidc_provider" {
  description = "Whether to create the GitHub OIDC IAM identity provider (set false if one already exists in the account)"
  type        = bool
  default     = true
}

variable "environment" {
  description = "Stack environment tag value"
  type        = string
  default     = "persistent"
}

variable "existing_github_oidc_provider_arn" {
  description = "Existing GitHub OIDC provider ARN when create_github_oidc_provider is false"
  type        = string
  default     = ""
}

variable "github_branch" {
  description = "Git branch allowed to assume the GitHub deploy role"
  type        = string
  default     = "main"
}

variable "github_repo" {
  description = "GitHub repository in <owner>/<repo> format allowed to assume OIDC role"
  type        = string

  validation {
    condition     = can(regex("^[^/]+/[^/]+$", var.github_repo))
    error_message = "github_repo must be in '<owner>/<repo>' format."
  }
}

variable "monthly_budget_limit_usd" {
  description = "Monthly AWS Budget alert threshold in USD (alerts only, does not stop resources)"
  type        = string
  default     = "15.0"
}

variable "owner" {
  description = "Resource owner tag for cost tracking"
  type        = string
  default     = "portfolio-owner"
}

variable "project_name" {
  description = "Project prefix and tag value"
  type        = string
  default     = "fincore"
}

variable "tf_state_bucket_name" {
  description = "Persistent Terraform remote state bucket name (scoped for GitHub Actions OIDC IAM)"
  type        = string
}
