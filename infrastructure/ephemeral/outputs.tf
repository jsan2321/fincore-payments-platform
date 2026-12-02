output "alb_dns_name" {
  description = "Public ALB DNS name (requires X-Origin-Verify header)"
  value       = aws_lb.payments.dns_name
}

output "alerts_api_function_name" {
  description = "Alerts API Lambda function name"
  value       = aws_lambda_function.alerts_api.function_name
}

output "api_gateway_url" {
  description = "Base URL of the FinCore API Gateway HTTP API"
  value       = aws_apigatewayv2_api.main.api_endpoint
}

output "bedrock_guardrail_id" {
  description = "Bedrock Guardrail ID for alert explanations"
  value       = aws_bedrock_guardrail.alert_explanation.guardrail_id
}

output "cloudwatch_dashboard_url" {
  description = "AWS Console URL for the FinCore CloudWatch overview dashboard"
  value       = "https://${var.aws_region}.console.aws.amazon.com/cloudwatch/home?region=${var.aws_region}#dashboards:name=${aws_cloudwatch_dashboard.overview.dashboard_name}"
}

output "ecs_cluster_name" {
  description = "ECS Fargate cluster name"
  value       = aws_ecs_cluster.main.name
}

output "ecs_payments_service_name" {
  description = "ECS Fargate service name for Payments"
  value       = aws_ecs_service.payments.name
}

output "payments_to_risk_dlq_url" {
  description = "SQS DLQ URL for failed risk events"
  value       = aws_sqs_queue.payments_to_risk_dlq.url
}

output "payments_to_risk_queue_url" {
  description = "SQS queue URL from Payments to Risk"
  value       = aws_sqs_queue.payments_to_risk.url
}

output "rds_endpoint" {
  description = "Private RDS PostgreSQL endpoint"
  value       = aws_db_instance.postgres.endpoint
}

output "reports_bucket_name" {
  description = "Ephemeral S3 bucket name for daily reports"
  value       = aws_s3_bucket.reports.id
}

output "risk_scorer_function_name" {
  description = "Risk Scorer Lambda function name"
  value       = aws_lambda_function.risk_scorer.function_name
}
