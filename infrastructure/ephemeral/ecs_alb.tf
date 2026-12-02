# ---------------------------------------------------------------------------
# Public ALB enforcing X-Origin-Verify header from API Gateway
# ---------------------------------------------------------------------------

resource "aws_lb" "payments" {
  name               = "${local.name_prefix}-alb"
  internal           = false
  load_balancer_type = "application"
  security_groups    = [aws_security_group.alb.id]
  subnets            = aws_subnet.public[*].id
}

resource "aws_lb_target_group" "payments" {
  name        = "${local.name_prefix}-payments-tg"
  port        = 8080
  protocol    = "HTTP"
  target_type = "ip"
  vpc_id      = aws_vpc.main.id

  deregistration_delay = 15

  health_check {
    path                = "/actuator/health/readiness"
    matcher             = "200"
    interval            = 15
    timeout             = 5
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.payments.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type = "fixed-response"

    fixed_response {
      content_type = "application/json"
      message_body = "{\"error\":\"Direct ALB access forbidden\"}"
      status_code  = "403"
    }
  }
}

resource "aws_lb_listener_rule" "origin_verify" {
  listener_arn = aws_lb_listener.http.arn
  priority     = 1

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.payments.arn
  }

  condition {
    http_header {
      http_header_name = "X-Origin-Verify"
      values           = [random_password.origin_verify.result]
    }
  }
}

# ---------------------------------------------------------------------------
# ECS Fargate Payments Service + Explicit 7-day Log Group + Least-Privilege IAM
# ---------------------------------------------------------------------------

resource "aws_cloudwatch_log_group" "payments" {
  name              = "/ecs/${local.name_prefix}-payments"
  retention_in_days = 7
}

data "aws_iam_policy_document" "ecs_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["ecs-tasks.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "payments_exec" {
  name               = "${local.name_prefix}-payments-exec-role"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
}

resource "aws_iam_role_policy_attachment" "payments_exec_managed" {
  role       = aws_iam_role.payments_exec.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

data "aws_iam_policy_document" "payments_exec_ssm" {
  statement {
    sid    = "ReadRuntimeSsmSecrets"
    effect = "Allow"
    actions = [
      "ssm:GetParameters",
      "ssm:GetParameter"
    ]
    resources = [
      aws_ssm_parameter.rds_password.arn,
      aws_ssm_parameter.origin_verify.arn
    ]
  }
}

resource "aws_iam_role_policy" "payments_exec_ssm" {
  name   = "${local.name_prefix}-payments-exec-ssm"
  role   = aws_iam_role.payments_exec.id
  policy = data.aws_iam_policy_document.payments_exec_ssm.json
}

resource "aws_iam_role" "payments_task" {
  name               = "${local.name_prefix}-payments-task-role"
  assume_role_policy = data.aws_iam_policy_document.ecs_assume_role.json
}

data "aws_iam_policy_document" "payments_task" {
  statement {
    sid    = "PublishToRiskQueue"
    effect = "Allow"
    actions = [
      "sqs:SendMessage",
      "sqs:SendMessageBatch"
    ]
    resources = [aws_sqs_queue.payments_to_risk.arn]
  }

  statement {
    sid       = "PublishPaymentsMetrics"
    effect    = "Allow"
    actions   = ["cloudwatch:PutMetricData"]
    resources = ["*"]

    condition {
      test     = "StringEquals"
      variable = "cloudwatch:namespace"
      values   = ["FinCore/Payments"]
    }
  }
}

resource "aws_iam_role_policy" "payments_task" {
  name   = "${local.name_prefix}-payments-task-policy"
  role   = aws_iam_role.payments_task.id
  policy = data.aws_iam_policy_document.payments_task.json
}

resource "aws_ecs_cluster" "main" {
  name = "${local.name_prefix}-cluster"
}

resource "aws_ecs_task_definition" "payments" {
  family                   = "${local.name_prefix}-payments"
  network_mode             = "awsvpc"
  requires_compatibilities = ["FARGATE"]
  cpu                      = "512"
  memory                   = "1024"
  execution_role_arn       = aws_iam_role.payments_exec.arn
  task_role_arn            = aws_iam_role.payments_task.arn

  container_definitions = jsonencode([
    {
      name      = "payments"
      image     = "${var.ecr_repository_url}:${var.image_tag}"
      essential = true
      portMappings = [
        {
          containerPort = 8080
          hostPort      = 8080
          protocol      = "tcp"
        }
      ]
      environment = [
        { name = "SERVER_PORT", value = "8080" },
        { name = "SPRING_DATASOURCE_URL", value = "jdbc:postgresql://${aws_db_instance.postgres.endpoint}/fincore?currentSchema=payments&sslmode=require" },
        { name = "SPRING_DATASOURCE_USERNAME", value = "payments_app" },
        { name = "JWT_ISSUER_URI", value = var.cognito_issuer_uri },
        { name = "JWT_AUDIENCE", value = var.cognito_app_client_id },
        { name = "AWS_REGION", value = var.aws_region },
        { name = "SQS_PAYMENTS_TO_RISK_URL", value = aws_sqs_queue.payments_to_risk.url },
        { name = "SWAGGER_UI_ENABLED", value = "true" }
      ]
      secrets = [
        { name = "SPRING_DATASOURCE_PASSWORD", valueFrom = aws_ssm_parameter.rds_password.arn },
        { name = "ORIGIN_VERIFY_SECRET", valueFrom = aws_ssm_parameter.origin_verify.arn }
      ]
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.payments.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "payments"
        }
      }
      healthCheck = {
        command     = ["CMD-SHELL", "wget -qO- http://localhost:8080/actuator/health/readiness || exit 1"]
        interval    = 15
        timeout     = 5
        retries     = 3
        startPeriod = 45
      }
    }
  ])
}

resource "aws_ecs_service" "payments" {
  name            = "${local.name_prefix}-payments"
  cluster         = aws_ecs_cluster.main.id
  task_definition = aws_ecs_task_definition.payments.arn
  desired_count   = var.payments_desired_count
  launch_type     = "FARGATE"

  health_check_grace_period_seconds = 60

  network_configuration {
    subnets          = aws_subnet.public[*].id
    security_groups  = [aws_security_group.payments_ecs.id]
    assign_public_ip = true
  }

  load_balancer {
    target_group_arn = aws_lb_target_group.payments.arn
    container_name   = "payments"
    container_port   = 8080
  }

  depends_on = [aws_lb_listener_rule.origin_verify]
}
