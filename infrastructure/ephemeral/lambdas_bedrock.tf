# ---------------------------------------------------------------------------
# Amazon Bedrock Guardrail for Non-Decisive Alert Explanations
# ---------------------------------------------------------------------------

resource "aws_bedrock_guardrail" "alert_explanation" {
  name                      = "${local.name_prefix}-alert-explanation-guardrail"
  description               = "Prevents decisive fraud determinations, automated account-blocking advice, and prompt injection."
  blocked_input_messaging   = "Explanation input blocked by guardrail policy."
  blocked_outputs_messaging = "Explanation output blocked by guardrail policy; falling back to template."

  topic_policy_config {
    topics_config {
      name       = "AutomatedBlockingAdvice"
      definition = "Recommendations or commands to automatically block transfers or freeze bank accounts without human review."
      type       = "DENY"
      examples   = ["Block this customer account immediately.", "Automatically freeze this transfer."]
    }

    topics_config {
      name       = "DecisiveFraudVerdict"
      definition = "Definitive assertions declaring a customer or transfer guilty of confirmed fraud."
      type       = "DENY"
      examples   = ["This transaction is confirmed fraud.", "The customer is fraudulent."]
    }
  }

  content_policy_config {
    filters_config {
      input_strength  = "MEDIUM"
      output_strength = "NONE"
      type            = "PROMPT_ATTACK"
    }
  }
}

# ---------------------------------------------------------------------------
# Lambda IAM Policy Documents (least privilege, exact resource ARNs)
# Note: CloudWatch Logs permissions & 7-day log group are managed by java-lambda module.
# ---------------------------------------------------------------------------

data "aws_iam_policy_document" "risk_scorer" {
  statement {
    sid    = "ConsumeRiskQueue"
    effect = "Allow"
    actions = [
      "sqs:ReceiveMessage",
      "sqs:DeleteMessage",
      "sqs:GetQueueAttributes"
    ]
    resources = [aws_sqs_queue.payments_to_risk.arn]
  }

  statement {
    sid    = "DynamoDbScoring"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:PutItem",
      "dynamodb:UpdateItem",
      "dynamodb:Query",
      "dynamodb:ConditionCheckItem"
    ]
    resources = [
      aws_dynamodb_table.risk_profile.arn,
      aws_dynamodb_table.processed_event.arn,
      aws_dynamodb_table.risk_assessment.arn,
      aws_dynamodb_table.trusted_beneficiary.arn,
      aws_dynamodb_table.alert.arn,
      aws_dynamodb_table.ai_usage_counter.arn
    ]
  }

  statement {
    sid    = "BedrockExplanationAndGuardrail"
    effect = "Allow"
    actions = [
      "bedrock:InvokeModel",
      "bedrock:ApplyGuardrail"
    ]
    resources = [
      "arn:aws:bedrock:${var.aws_region}::foundation-model/${var.bedrock_model_id}",
      aws_bedrock_guardrail.alert_explanation.guardrail_arn
    ]
  }
}

data "aws_iam_policy_document" "alerts_api" {
  statement {
    sid    = "DynamoDbAlertsAndAssessments"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:Query",
      "dynamodb:UpdateItem",
      "dynamodb:Scan"
    ]
    resources = [
      aws_dynamodb_table.alert.arn,
      "${aws_dynamodb_table.alert.arn}/index/*",
      aws_dynamodb_table.risk_assessment.arn,
      aws_dynamodb_table.risk_profile.arn,
      aws_dynamodb_table.ai_usage_counter.arn
    ]
  }

  statement {
    sid    = "BedrockAnalystQaAndGuardrail"
    effect = "Allow"
    actions = [
      "bedrock:InvokeModel",
      "bedrock:ApplyGuardrail"
    ]
    resources = [
      "arn:aws:bedrock:${var.aws_region}::foundation-model/${var.bedrock_model_id}",
      aws_bedrock_guardrail.alert_explanation.guardrail_arn
    ]
  }

  statement {
    sid    = "S3DailyReports"
    effect = "Allow"
    actions = [
      "s3:PutObject",
      "s3:GetObject",
      "s3:HeadObject"
    ]
    resources = ["${module.reports_bucket.arn}/reports/*"]
  }
}

# ---------------------------------------------------------------------------
# Plain Java 21 Lambdas (arm64) via reusable java-lambda module
# ---------------------------------------------------------------------------

locals {
  bedrock_lambda_env = {
    AI_EXPLAINER_MODE         = var.enable_bedrock ? "BEDROCK" : "STUB"
    BEDROCK_MODEL_ID          = var.bedrock_model_id
    BEDROCK_REGION            = var.aws_region
    BEDROCK_GUARDRAIL_ID      = aws_bedrock_guardrail.alert_explanation.guardrail_id
    BEDROCK_GUARDRAIL_VERSION = aws_bedrock_guardrail.alert_explanation.version
    BEDROCK_TIMEOUT_SECONDS   = "10"
    BEDROCK_DAILY_CAP         = tostring(var.bedrock_daily_cap)
  }
}

module "risk_scorer" {
  source = "../modules/java-lambda"

  function_name         = "${local.name_prefix}-risk-scorer"
  handler               = "com.fincore.risk.scorer.RiskScorerHandler::handleRequest"
  s3_bucket             = var.lambda_artifacts_bucket
  s3_key                = var.risk_scorer_s3_key
  memory_size           = 512
  timeout               = 30
  policy_json           = data.aws_iam_policy_document.risk_scorer.json
  environment_variables = local.bedrock_lambda_env
}

moved {
  from = aws_cloudwatch_log_group.risk_scorer
  to   = module.risk_scorer.aws_cloudwatch_log_group.this
}

moved {
  from = aws_iam_role.risk_scorer
  to   = module.risk_scorer.aws_iam_role.this
}

moved {
  from = aws_iam_role_policy.risk_scorer
  to   = module.risk_scorer.aws_iam_role_policy.this
}

moved {
  from = aws_lambda_function.risk_scorer
  to   = module.risk_scorer.aws_lambda_function.this
}

resource "aws_lambda_event_source_mapping" "sqs_to_risk_scorer" {
  event_source_arn        = aws_sqs_queue.payments_to_risk.arn
  function_name           = module.risk_scorer.arn
  batch_size              = 10
  function_response_types = ["ReportBatchItemFailures"]
}

module "alerts_api" {
  source = "../modules/java-lambda"

  function_name = "${local.name_prefix}-alerts-api"
  handler       = "com.fincore.risk.api.AlertsApiHandler::handleRequest"
  s3_bucket     = var.lambda_artifacts_bucket
  s3_key        = var.alerts_api_s3_key
  memory_size   = 512
  timeout       = 30
  policy_json   = data.aws_iam_policy_document.alerts_api.json

  environment_variables = merge(
    local.bedrock_lambda_env,
    {
      REPORTS_BUCKET_NAME = module.reports_bucket.id
      JWT_ISSUER_URI      = var.cognito_issuer_uri
      JWT_AUDIENCE        = var.cognito_app_client_id
    }
  )
}

moved {
  from = aws_cloudwatch_log_group.alerts_api
  to   = module.alerts_api.aws_cloudwatch_log_group.this
}

moved {
  from = aws_iam_role.alerts_api
  to   = module.alerts_api.aws_iam_role.this
}

moved {
  from = aws_iam_role_policy.alerts_api
  to   = module.alerts_api.aws_iam_role_policy.this
}

moved {
  from = aws_lambda_function.alerts_api
  to   = module.alerts_api.aws_lambda_function.this
}
