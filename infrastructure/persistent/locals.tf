locals {
  name_prefix       = "${var.project_name}-${var.environment}"
  oidc_sub_main     = "repo:${var.github_repo}:ref:refs/heads/${var.github_branch}"
  oidc_provider_arn = var.create_github_oidc_provider ? aws_iam_openid_connect_provider.github[0].arn : var.existing_github_oidc_provider_arn
}
