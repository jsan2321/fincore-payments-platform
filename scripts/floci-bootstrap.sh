#!/usr/bin/env sh
set -eu

ENDPOINT_URL="${AWS_ENDPOINT_URL:-http://localhost:4566}"
REGION="${AWS_DEFAULT_REGION:-us-east-1}"
export AWS_ACCESS_KEY_ID="${AWS_ACCESS_KEY_ID:-test}"
export AWS_SECRET_ACCESS_KEY="${AWS_SECRET_ACCESS_KEY:-test}"
export AWS_DEFAULT_REGION="$REGION"
export AWS_PAGER=""

AWS_CMD="aws --endpoint-url=${ENDPOINT_URL} --region=${REGION}"

echo "[floci-bootstrap] Using endpoint: ${ENDPOINT_URL} (region: ${REGION})"

# 1. SQS DLQ + main queue with maxReceiveCount=5 (SRS 3.1)
DLQ_URL="$($AWS_CMD sqs create-queue \
  --queue-name q-payments-to-risk-dlq \
  --attributes MessageRetentionPeriod=1209600 \
  --query QueueUrl --output text)"

DLQ_ARN="$($AWS_CMD sqs get-queue-attributes \
  --queue-url "$DLQ_URL" \
  --attribute-names QueueArn \
  --query Attributes.QueueArn --output text)"

REDRIVE_POLICY=$(printf '{"deadLetterTargetArn":"%s","maxReceiveCount":"5"}' "$DLQ_ARN")
ESCAPED_REDRIVE=$(printf '%s' "$REDRIVE_POLICY" | sed 's/"/\\"/g')
QUEUE_ATTRS=$(printf '{"VisibilityTimeout":"180","MessageRetentionPeriod":"345600","RedrivePolicy":"%s"}' "$ESCAPED_REDRIVE")

$AWS_CMD sqs create-queue \
  --queue-name q-payments-to-risk \
  --attributes "$QUEUE_ATTRS" \
  --query QueueUrl --output text >/dev/null

echo "[floci-bootstrap] SQS queues ready: q-payments-to-risk, q-payments-to-risk-dlq"

# 2. DynamoDB tables (SRS 6.3 multi-table + AiUsageCounter)
create_table_if_missing() {
  table_name="$1"
  shift
  if $AWS_CMD dynamodb describe-table --table-name "$table_name" >/dev/null 2>&1; then
    echo "[floci-bootstrap] DynamoDB table already exists: ${table_name}"
  else
    $AWS_CMD dynamodb create-table --table-name "$table_name" "$@" >/dev/null
    echo "[floci-bootstrap] Created DynamoDB table: ${table_name}"
  fi
}

create_table_if_missing RiskProfile \
  --attribute-definitions AttributeName=accountId,AttributeType=S \
  --key-schema AttributeName=accountId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

create_table_if_missing ProcessedEvent \
  --attribute-definitions AttributeName=eventId,AttributeType=S \
  --key-schema AttributeName=eventId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

$AWS_CMD dynamodb update-time-to-live \
  --table-name ProcessedEvent \
  --time-to-live-specification Enabled=true,AttributeName=ttl >/dev/null 2>&1 || true

create_table_if_missing RiskAssessment \
  --attribute-definitions AttributeName=transferId,AttributeType=S \
  --key-schema AttributeName=transferId,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

create_table_if_missing TrustedBeneficiary \
  --attribute-definitions AttributeName=ownerId,AttributeType=S AttributeName=destinationAccountId,AttributeType=S \
  --key-schema AttributeName=ownerId,KeyType=HASH AttributeName=destinationAccountId,KeyType=RANGE \
  --billing-mode PAY_PER_REQUEST

create_table_if_missing Alert \
  --attribute-definitions AttributeName=alertId,AttributeType=S AttributeName=status,AttributeType=S AttributeName=createdAt,AttributeType=S \
  --key-schema AttributeName=alertId,KeyType=HASH \
  --global-secondary-indexes '[{"IndexName":"status-createdAt-index","KeySchema":[{"AttributeName":"status","KeyType":"HASH"},{"AttributeName":"createdAt","KeyType":"RANGE"}],"Projection":{"ProjectionType":"ALL"}}]' \
  --billing-mode PAY_PER_REQUEST

create_table_if_missing AiUsageCounter \
  --attribute-definitions AttributeName=dateUtc,AttributeType=S \
  --key-schema AttributeName=dateUtc,KeyType=HASH \
  --billing-mode PAY_PER_REQUEST

$AWS_CMD dynamodb update-time-to-live \
  --table-name AiUsageCounter \
  --time-to-live-specification Enabled=true,AttributeName=ttl >/dev/null 2>&1 || true

# 3. S3 reports bucket with 30-day expiration (FR-RPT-003)
BUCKET_NAME="fincore-reports-local"
if $AWS_CMD s3api head-bucket --bucket "$BUCKET_NAME" >/dev/null 2>&1; then
  echo "[floci-bootstrap] S3 bucket already exists: ${BUCKET_NAME}"
else
  $AWS_CMD s3api create-bucket --bucket "$BUCKET_NAME" >/dev/null
  echo "[floci-bootstrap] Created S3 bucket: ${BUCKET_NAME}"
fi

$AWS_CMD s3api put-bucket-lifecycle-configuration \
  --bucket "$BUCKET_NAME" \
  --lifecycle-configuration '{"Rules":[{"ID":"expire-reports-30d","Status":"Enabled","Filter":{"Prefix":""},"Expiration":{"Days":30}}]}' >/dev/null 2>&1 || true

echo "[floci-bootstrap] Bootstrap complete."
