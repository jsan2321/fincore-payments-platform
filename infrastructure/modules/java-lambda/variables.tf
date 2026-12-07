variable "architectures" {
  description = "Instruction set architectures supported by the Lambda function"
  type        = list(string)
  default     = ["arm64"]

  validation {
    condition     = length(var.architectures) == 1 && contains(["arm64", "x86_64"], try(var.architectures[0], ""))
    error_message = "Architectures must contain a single value: arm64 or x86_64."
  }
}

variable "environment_variables" {
  description = "Environment variables passed to the Lambda function"
  type        = map(string)
  default     = {}
}

variable "function_name" {
  description = "Full AWS Lambda function name (also used for the CloudWatch Log Group and IAM role)"
  type        = string
}

variable "handler" {
  description = "Lambda Java entrypoint in package.Class::method format"
  type        = string
}

variable "log_retention_days" {
  description = "CloudWatch Log Group retention period in days (explicit for clean teardown)"
  type        = number
  default     = 7

  validation {
    condition     = var.log_retention_days >= 1
    error_message = "Log retention days must be at least 1."
  }
}

variable "memory_size" {
  description = "Amount of memory in MB allocated to the Lambda function"
  type        = number
  default     = 512

  validation {
    condition     = var.memory_size >= 128 && var.memory_size <= 10240
    error_message = "Memory size must be between 128 and 10240 MB."
  }
}

variable "policy_json" {
  description = "Optional JSON-encoded IAM policy document merged with least-privilege CloudWatch Logs permissions"
  type        = string
  default     = null
}

variable "runtime" {
  description = "AWS Lambda runtime identifier"
  type        = string
  default     = "java21"
}

variable "s3_bucket" {
  description = "S3 bucket containing the shaded Lambda deployment JAR"
  type        = string
}

variable "s3_key" {
  description = "S3 object key for the shaded Lambda deployment JAR"
  type        = string
}

variable "timeout" {
  description = "Lambda execution timeout in seconds"
  type        = number
  default     = 30

  validation {
    condition     = var.timeout >= 1 && var.timeout <= 900
    error_message = "Timeout must be between 1 and 900 seconds."
  }
}
