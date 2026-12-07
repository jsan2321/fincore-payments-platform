variable "bucket_name" {
  description = "Globally unique name of the S3 bucket"
  type        = string

  validation {
    condition     = length(var.bucket_name) >= 3 && length(var.bucket_name) <= 63
    error_message = "S3 bucket name must be between 3 and 63 characters."
  }
}

variable "enable_versioning" {
  description = "Whether S3 object versioning is enabled"
  type        = bool
  default     = false
}

variable "expiration_days" {
  description = "Number of days after which current objects expire"
  type        = number
  default     = 30

  validation {
    condition     = var.expiration_days >= 1
    error_message = "Expiration days must be at least 1."
  }
}

variable "force_destroy" {
  description = "Allow destroying non-empty bucket (demo-only teardown setting; keep false in persistent/prod)"
  type        = bool
  default     = false
}

variable "lifecycle_prefix" {
  description = "Optional key prefix filter for the expiration lifecycle rule; empty string applies to all objects"
  type        = string
  default     = ""
}

variable "lifecycle_rule_id" {
  description = "Identifier for the S3 lifecycle expiration rule"
  type        = string
  default     = "expire-objects"
}

variable "noncurrent_expiration_days" {
  description = "Optional number of days after which noncurrent object versions expire (requires versioning)"
  type        = number
  default     = null

  validation {
    condition     = coalesce(var.noncurrent_expiration_days, 1) >= 1
    error_message = "Noncurrent expiration days must be null or at least 1."
  }
}
