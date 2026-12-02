# ---------------------------------------------------------------------------
# API Gateway HTTP API (Cognito JWT Authorizer, Throttling, Edge Routing)
# ---------------------------------------------------------------------------

resource "aws_apigatewayv2_api" "main" {
  name          = "${local.name_prefix}-http-api"
  protocol_type = "HTTP"

  cors_configuration {
    allow_headers = ["Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-Id"]
    allow_methods = ["GET", "POST", "PATCH", "OPTIONS"]
    allow_origins = ["*"]
  }
}

resource "aws_cloudwatch_log_group" "apigw" {
  name              = "/aws/apigateway/${local.name_prefix}"
  retention_in_days = 7
}

resource "aws_apigatewayv2_stage" "default" {
  api_id      = aws_apigatewayv2_api.main.id
  name        = "$default"
  auto_deploy = true

  default_route_settings {
    throttling_rate_limit  = 20
    throttling_burst_limit = 40
  }

  access_log_settings {
    destination_arn = aws_cloudwatch_log_group.apigw.arn
    format = jsonencode({
      requestId    = "$context.requestId"
      httpMethod   = "$context.httpMethod"
      routeKey     = "$context.routeKey"
      status       = "$context.status"
      responseTime = "$context.responseLatency"
    })
  }
}

resource "aws_apigatewayv2_authorizer" "cognito" {
  api_id           = aws_apigatewayv2_api.main.id
  authorizer_type  = "JWT"
  identity_sources = ["$request.header.Authorization"]
  name             = "cognito-jwt"

  jwt_configuration {
    audience = [var.cognito_app_client_id]
    issuer   = var.cognito_issuer_uri
  }
}

# ---------------------------------------------------------------------------
# Payments HTTP Proxy Integration (ALB + X-Origin-Verify header injection)
# ---------------------------------------------------------------------------

locals {
  payments_routes = [
    "POST /v1/accounts",
    "GET /v1/accounts",
    "GET /v1/accounts/{id}",
    "PATCH /v1/accounts/{id}/status",
    "POST /v1/deposits",
    "POST /v1/transfers",
    "GET /v1/transfers",
    "GET /v1/transfers/{id}",
    "GET /v1/wallets/{accountId}",
    "GET /v1/wallets/{accountId}/ledger"
  ]

  alerts_routes = [
    "GET /v1/alerts",
    "GET /v1/alerts/{id}",
    "PATCH /v1/alerts/{id}",
    "POST /v1/alerts/{id}/ask",
    "GET /v1/risk/assessments/{transferId}",
    "POST /v1/reports",
    "GET /v1/reports/{id}"
  ]
}

resource "aws_apigatewayv2_integration" "payments_alb" {
  for_each = toset(local.payments_routes)

  api_id             = aws_apigatewayv2_api.main.id
  integration_type   = "HTTP_PROXY"
  integration_method = split(" ", each.value)[0]
  integration_uri    = "http://${aws_lb.payments.dns_name}${split(" ", each.value)[1]}"
  request_parameters = {
    "overwrite:header.X-Origin-Verify" = random_password.origin_verify.result
  }
}

resource "aws_apigatewayv2_route" "payments" {
  for_each = toset(local.payments_routes)

  api_id             = aws_apigatewayv2_api.main.id
  route_key          = each.value
  authorization_type = "JWT"
  authorizer_id      = aws_apigatewayv2_authorizer.cognito.id
  target             = "integrations/${aws_apigatewayv2_integration.payments_alb[each.value].id}"
}

# ---------------------------------------------------------------------------
# Risk & Alerts Lambda Proxy Integration
# ---------------------------------------------------------------------------

resource "aws_apigatewayv2_integration" "alerts_api" {
  api_id                 = aws_apigatewayv2_api.main.id
  integration_type       = "AWS_PROXY"
  integration_uri        = aws_lambda_function.alerts_api.invoke_arn
  payload_format_version = "2.0"
}

resource "aws_apigatewayv2_route" "alerts" {
  for_each = toset(local.alerts_routes)

  api_id             = aws_apigatewayv2_api.main.id
  route_key          = each.value
  authorization_type = "JWT"
  authorizer_id      = aws_apigatewayv2_authorizer.cognito.id
  target             = "integrations/${aws_apigatewayv2_integration.alerts_api.id}"
}

resource "aws_lambda_permission" "apigw_alerts_api" {
  statement_id  = "AllowExecutionFromAPIGateway"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.alerts_api.function_name
  principal     = "apigateway.amazonaws.com"
  source_arn    = "${aws_apigatewayv2_api.main.execution_arn}/*/*"
}
