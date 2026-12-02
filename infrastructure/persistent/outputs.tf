output "aws_account_id" {
  description = "AWS Account ID hosting the persistent stack"
  value       = data.aws_caller_identity.current.account_id
}

output "cognito_app_client_id" {
  description = "Cognito App Client ID used as JWT audience"
  value       = aws_cognito_user_pool_client.app.id
}

output "cognito_issuer_uri" {
  description = "Cognito issuer URI for JWT validation"
  value       = "https://cognito-idp.${var.aws_region}.amazonaws.com/${aws_cognito_user_pool.main.id}"
}

output "cognito_user_pool_arn" {
  description = "Cognito User Pool ARN"
  value       = aws_cognito_user_pool.main.arn
}

output "cognito_user_pool_id" {
  description = "Cognito User Pool ID"
  value       = aws_cognito_user_pool.main.id
}

output "ecr_repository_url" {
  description = "ECR repository URL for Payments container images"
  value       = aws_ecr_repository.payments.repository_url
}

output "github_deploy_role_arn" {
  description = "IAM Role ARN assumed by GitHub Actions OIDC"
  value       = aws_iam_role.github_deploy.arn
}

output "lambda_artifacts_bucket_name" {
  description = "S3 bucket storing shaded Lambda deployment packages"
  value       = aws_s3_bucket.lambda_artifacts.id
}
