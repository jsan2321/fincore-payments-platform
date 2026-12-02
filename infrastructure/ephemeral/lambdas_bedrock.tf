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
      output_strength = "MEDIUM"
      type            = "PROMPT_ATTACK"
    }
  }
}

# ---------------------------------------------------------------------------
# CloudWatch Log Groups (explicit 7-day retention for clean teardown)
# ---------------------------------------------------------------------------

resource "aws_cloudwatch_log_group" "risk_scorer" {
  name              = "/aws/lambda/${local.name_prefix}-risk-scorer"
  retention_in_days = 7
}

resource "aws_cloudwatch_log_group" "alerts_api" {
  name              = "/aws/lambda/${local.name_prefix}-alerts-api"
  retention_in_days = 7
}

# ---------------------------------------------------------------------------
# Lambda IAM Roles (least privilege, exact resource ARNs)
# ---------------------------------------------------------------------------

data "aws_iam_policy_document" "lambda_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["lambda.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "risk_scorer" {
  name               = "${local.name_prefix}-risk-scorer-role"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
}

data "aws_iam_policy_document" "risk_scorer" {
  statement {
    sid    = "Logs"
    effect = "Allow"
    actions = [
      "logs:CreateLogStream",
      "logs:PutLogEvents"
    ]
    resources = ["${aws_cloudwatch_log_group.risk_scorer.arn}:*"]
  }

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

resource "aws_iam_role_policy" "risk_scorer" {
  name   = "${local.name_prefix}-risk-scorer-policy"
  role   = aws_iam_role.risk_scorer.id
  policy = data.aws_iam_policy_document.risk_scorer.json
}

resource "aws_iam_role" "alerts_api" {
  name               = "${local.name_prefix}-alerts-api-role"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
}

data "aws_iam_policy_document" "alerts_api" {
  statement {
    sid    = "Logs"
    effect = "Allow"
    actions = [
      "logs:CreateLogStream",
      "logs:PutLogEvents"
    ]
    resources = ["${aws_cloudwatch_log_group.alerts_api.arn}:*"]
  }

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
    resources = ["${aws_s3_bucket.reports.arn}/reports/*"]
  }
}

resource "aws_iam_role_policy" "alerts_api" {
  name   = "${local.name_prefix}-alerts-api-policy"
  role   = aws_iam_role.alerts_api.id
  policy = data.aws_iam_policy_document.alerts_api.json
}

# ---------------------------------------------------------------------------
# Plain Java 21 Lambdas (arm64)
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

resource "aws_lambda_function" "risk_scorer" {
  function_name = "${local.name_prefix}-risk-scorer"
  role          = aws_iam_role.risk_scorer.arn
  handler       = "com.fincore.risk.scorer.RiskScorerHandler::handleRequest"
  runtime       = "java21"
  architectures = ["arm64"]

  s3_bucket = var.lambda_artifacts_bucket
  s3_key    = var.risk_scorer_s3_key

  memory_size = 512
  timeout     = 30

  environment {
    variables = local.bedrock_lambda_env
  }

  depends_on = [aws_cloudwatch_log_group.risk_scorer]
}

resource "aws_lambda_event_source_mapping" "sqs_to_risk_scorer" {
  event_source_arn        = aws_sqs_queue.payments_to_risk.arn
  function_name           = aws_lambda_function.risk_scorer.arn
  batch_size              = 10
  function_response_types = ["ReportBatchItemFailures"]
}

resource "aws_lambda_function" "alerts_api" {
  function_name = "${local.name_prefix}-alerts-api"
  role          = aws_iam_role.alerts_api.arn
  handler       = "com.fincore.risk.api.AlertsApiHandler::handleRequest"
  runtime       = "java21"
  architectures = ["arm64"]

  s3_bucket = var.lambda_artifacts_bucket
  s3_key    = var.alerts_api_s3_key

  memory_size = 512
  timeout     = 30

  environment {
    variables = merge(
      local.bedrock_lambda_env,
      {
        REPORTS_BUCKET_NAME = aws_s3_bucket.reports.id
        JWT_ISSUER_URI      = var.cognito_issuer_uri
        JWT_AUDIENCE        = var.cognito_app_client_id
      }
    )
  }

  depends_on = [aws_cloudwatch_log_group.alerts_api]
}
