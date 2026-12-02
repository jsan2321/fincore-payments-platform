variable "alerts_api_s3_key" {
  description = "S3 object key for alerts-api shaded Lambda JAR inside lambda_artifacts_bucket"
  type        = string
}

variable "aws_region" {
  description = "AWS region for ephemeral demo infrastructure"
  type        = string
  default     = "us-east-1"
}

variable "bedrock_daily_cap" {
  description = "Maximum Bedrock invocations per UTC day before template fallback"
  type        = number
  default     = 50
}

variable "bedrock_model_id" {
  description = "Amazon Bedrock foundation model ID for alert explanations"
  type        = string
  default     = "amazon.nova-micro-v1:0"
}

variable "cognito_app_client_id" {
  description = "Cognito App Client ID from persistent stack (JWT audience)"
  type        = string
}

variable "cognito_issuer_uri" {
  description = "Cognito User Pool issuer URI from persistent stack"
  type        = string
}

variable "ecr_repository_url" {
  description = "ECR repository URL for Payments service image from persistent stack"
  type        = string
}

variable "enable_bedrock" {
  description = "Set true only during live AI demo windows; defaults false (stub explainer)"
  type        = bool
  default     = false
}

variable "environment" {
  description = "Ephemeral stack environment tag value"
  type        = string
  default     = "ephemeral"
}

variable "image_tag" {
  description = "Immutable git SHA tag of the Payments container image in ECR"
  type        = string
}

variable "lambda_artifacts_bucket" {
  description = "Persistent S3 bucket containing shaded Lambda JAR artifacts"
  type        = string
}

variable "owner" {
  description = "Resource owner tag for cost tracking"
  type        = string
  default     = "portfolio-owner"
}

variable "payments_desired_count" {
  description = "Desired ECS Fargate task count for Payments"
  type        = number
  default     = 1
}

variable "project_name" {
  description = "Project prefix and tag value"
  type        = string
  default     = "fincore"
}

variable "risk_scorer_s3_key" {
  description = "S3 object key for risk-scorer shaded Lambda JAR inside lambda_artifacts_bucket"
  type        = string
}

variable "vpc_cidr" {
  description = "CIDR block for ephemeral VPC"
  type        = string
  default     = "10.0.0.0/16"
}
