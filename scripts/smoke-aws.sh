#!/usr/bin/env sh
set -eu

: "${API_GATEWAY_URL:?Set API_GATEWAY_URL}"
: "${COGNITO_APP_CLIENT_ID:?Set COGNITO_APP_CLIENT_ID}"
: "${SMOKE_ADMIN_EMAIL:?Set SMOKE_ADMIN_EMAIL}"
: "${SMOKE_ADMIN_PASSWORD:?Set SMOKE_ADMIN_PASSWORD}"
: "${SMOKE_CUSTOMER_EMAIL:?Set SMOKE_CUSTOMER_EMAIL}"
: "${SMOKE_CUSTOMER_PASSWORD:?Set SMOKE_CUSTOMER_PASSWORD}"
: "${SMOKE_ANALYST_EMAIL:?Set SMOKE_ANALYST_EMAIL}"
: "${SMOKE_ANALYST_PASSWORD:?Set SMOKE_ANALYST_PASSWORD}"

REGION="${AWS_REGION:-us-east-1}"

login() {
  email="$1"
  password="$2"
  aws cognito-idp initiate-auth \
    --region "$REGION" \
    --auth-flow USER_PASSWORD_AUTH \
    --client-id "$COGNITO_APP_CLIENT_ID" \
    --auth-parameters "USERNAME=${email},PASSWORD=${password}" \
    --query 'AuthenticationResult.IdToken' \
    --output text
}

ADMIN_TOKEN="$(login "$SMOKE_ADMIN_EMAIL" "$SMOKE_ADMIN_PASSWORD")"
CUST_TOKEN="$(login "$SMOKE_CUSTOMER_EMAIL" "$SMOKE_CUSTOMER_PASSWORD")"
ANALYST_TOKEN="$(login "$SMOKE_ANALYST_EMAIL" "$SMOKE_ANALYST_PASSWORD")"

echo "[smoke-aws] Creating customer accounts..."
SRC_JSON="$(curl -fsS -X POST "${API_GATEWAY_URL}/v1/accounts" \
  -H "Authorization: Bearer ${CUST_TOKEN}" -H "Content-Type: application/json" -d '{"currency":"PEN"}')"
DEST_JSON="$(curl -fsS -X POST "${API_GATEWAY_URL}/v1/accounts" \
  -H "Authorization: Bearer ${CUST_TOKEN}" -H "Content-Type: application/json" -d '{"currency":"PEN"}')"

SRC_ID="$(printf '%s' "$SRC_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['accountId'])")"
SRC_NUM="$(printf '%s' "$SRC_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['accountNumber'])")"
DEST_NUM="$(printf '%s' "$DEST_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['accountNumber'])")"

echo "[smoke-aws] Funding source account ${SRC_NUM}..."
curl -fsS -X POST "${API_GATEWAY_URL}/v1/deposits" \
  -H "Authorization: Bearer ${ADMIN_TOKEN}" \
  -H "Idempotency-Key: smoke-dep-$(date +%s)-1" \
  -H "Content-Type: application/json" \
  -d "{\"destinationAccountNumber\":\"${SRC_NUM}\",\"amount\":\"15000.00\",\"currency\":\"PEN\",\"reference\":\"AWS smoke funding\"}" >/dev/null

echo "[smoke-aws] Executing transfer to ${DEST_NUM}..."
TX_JSON="$(curl -fsS -X POST "${API_GATEWAY_URL}/v1/transfers" \
  -H "Authorization: Bearer ${CUST_TOKEN}" \
  -H "Idempotency-Key: smoke-tx-$(date +%s)-2" \
  -H "Content-Type: application/json" \
  -d "{\"sourceAccountId\":\"${SRC_ID}\",\"destinationAccountNumber\":\"${DEST_NUM}\",\"amount\":\"12000.00\",\"currency\":\"PEN\",\"reference\":\"AWS smoke transfer\"}")"

TRANSFER_ID="$(printf '%s' "$TX_JSON" | python3 -c "import sys,json; print(json.load(sys.stdin)['transferId'])")"
echo "[smoke-aws] Polling assessment for transferId=${TRANSFER_ID}..."

for _ in $(seq 1 15); do
  if curl -fsS -H "Authorization: Bearer ${ANALYST_TOKEN}" \
      "${API_GATEWAY_URL}/v1/risk/assessments/${TRANSFER_ID}" >/dev/null 2>&1; then
    echo "[smoke-aws] Assessment persisted. Smoke test PASSED."
    exit 0
  fi
  sleep 2
done

echo "[smoke-aws] Assessment not visible after 30s"
exit 1
