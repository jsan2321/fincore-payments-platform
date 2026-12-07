# ---------------------------------------------------------------------------
# SQS q-payments-to-risk + DLQ (maxReceiveCount = 5)
# ---------------------------------------------------------------------------

resource "aws_sqs_queue" "payments_to_risk_dlq" {
  name                      = "q-payments-to-risk-dlq"
  message_retention_seconds = 1209600
  sqs_managed_sse_enabled   = true
}

resource "aws_sqs_queue" "payments_to_risk" {
  name                       = "q-payments-to-risk"
  visibility_timeout_seconds = 180
  message_retention_seconds  = 345600
  sqs_managed_sse_enabled    = true

  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.payments_to_risk_dlq.arn
    maxReceiveCount     = 5
  })
}

# ---------------------------------------------------------------------------
# DynamoDB Multi-Table Design (PAY_PER_REQUEST, encrypted, TTL)
# ---------------------------------------------------------------------------

resource "aws_dynamodb_table" "risk_profile" {
  name         = "RiskProfile"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "accountId"

  attribute {
    name = "accountId"
    type = "S"
  }

  server_side_encryption {
    enabled = true
  }
}

resource "aws_dynamodb_table" "processed_event" {
  name         = "ProcessedEvent"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "eventId"

  attribute {
    name = "eventId"
    type = "S"
  }

  ttl {
    attribute_name = "ttl"
    enabled        = true
  }

  server_side_encryption {
    enabled = true
  }
}

resource "aws_dynamodb_table" "risk_assessment" {
  name         = "RiskAssessment"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "transferId"

  attribute {
    name = "transferId"
    type = "S"
  }

  server_side_encryption {
    enabled = true
  }
}

resource "aws_dynamodb_table" "trusted_beneficiary" {
  name         = "TrustedBeneficiary"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "ownerId"
  range_key    = "destinationAccountId"

  attribute {
    name = "ownerId"
    type = "S"
  }

  attribute {
    name = "destinationAccountId"
    type = "S"
  }

  server_side_encryption {
    enabled = true
  }
}

resource "aws_dynamodb_table" "alert" {
  name         = "Alert"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "alertId"

  attribute {
    name = "alertId"
    type = "S"
  }

  attribute {
    name = "status"
    type = "S"
  }

  attribute {
    name = "createdAt"
    type = "S"
  }

  global_secondary_index {
    name            = "status-createdAt-index"
    hash_key        = "status"
    range_key       = "createdAt"
    projection_type = "ALL"
  }

  server_side_encryption {
    enabled = true
  }
}

resource "aws_dynamodb_table" "ai_usage_counter" {
  name         = "AiUsageCounter"
  billing_mode = "PAY_PER_REQUEST"
  hash_key     = "dateUtc"

  attribute {
    name = "dateUtc"
    type = "S"
  }

  ttl {
    attribute_name = "ttl"
    enabled        = true
  }

  server_side_encryption {
    enabled = true
  }
}

# ---------------------------------------------------------------------------
# S3 Daily Reports Bucket (private, encrypted, 30-day expiry, force_destroy)
# ---------------------------------------------------------------------------

# Demo-only teardown setting (not for production): force_destroy = true
module "reports_bucket" {
  source = "../modules/secure-s3-bucket"

  bucket_name       = "${local.name_prefix}-reports-${local.account_id}"
  enable_versioning = false
  expiration_days   = 30
  force_destroy     = true
  lifecycle_prefix  = "reports/"
  lifecycle_rule_id = "expire-reports-after-30-days"
}

moved {
  from = aws_s3_bucket.reports
  to   = module.reports_bucket.aws_s3_bucket.this
}

moved {
  from = aws_s3_bucket_public_access_block.reports
  to   = module.reports_bucket.aws_s3_bucket_public_access_block.this
}

moved {
  from = aws_s3_bucket_server_side_encryption_configuration.reports
  to   = module.reports_bucket.aws_s3_bucket_server_side_encryption_configuration.this
}

moved {
  from = aws_s3_bucket_lifecycle_configuration.reports
  to   = module.reports_bucket.aws_s3_bucket_lifecycle_configuration.this
}

moved {
  from = aws_s3_bucket_policy.reports
  to   = module.reports_bucket.aws_s3_bucket_policy.this
}
