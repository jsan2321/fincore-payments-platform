# ---------------------------------------------------------------------------
# Runtime Secrets in SSM Parameter Store (SecureString)
# ---------------------------------------------------------------------------

resource "random_password" "rds_password" {
  length           = 24
  special          = true
  override_special = "!#$%&*()-_=+[]{}:?"
}

resource "random_password" "origin_verify" {
  length  = 40
  special = false
}

resource "aws_ssm_parameter" "rds_password" {
  name  = "/${var.project_name}/${var.environment}/payments/db-password"
  type  = "SecureString"
  value = random_password.rds_password.result
}

resource "aws_ssm_parameter" "origin_verify" {
  name  = "/${var.project_name}/${var.environment}/origin-verify"
  type  = "SecureString"
  value = random_password.origin_verify.result
}

# ---------------------------------------------------------------------------
# Private RDS PostgreSQL (single AZ, encrypted, demo teardown enabled)
# ---------------------------------------------------------------------------

resource "aws_db_subnet_group" "isolated" {
  name       = "${local.name_prefix}-db-subnets"
  subnet_ids = aws_subnet.isolated[*].id

  tags = {
    Name = "${local.name_prefix}-db-subnets"
  }
}

resource "aws_db_instance" "postgres" {
  identifier     = "${local.name_prefix}-postgres"
  engine         = "postgres"
  engine_version = "16"
  instance_class = "db.t4g.micro"

  allocated_storage = 20
  storage_type      = "gp3"
  storage_encrypted = true

  db_name  = "fincore"
  username = "payments_app"
  password = random_password.rds_password.result

  db_subnet_group_name   = aws_db_subnet_group.isolated.name
  vpc_security_group_ids = [aws_security_group.rds.id]
  publicly_accessible    = false
  multi_az               = false

  # Demo-only teardown settings (not for production)
  deletion_protection      = false
  skip_final_snapshot      = true
  delete_automated_backups = true
  backup_retention_period  = 0
  apply_immediately        = true
}
