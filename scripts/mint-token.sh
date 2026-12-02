#!/usr/bin/env sh
set -eu

SUB="11111111-1111-1111-1111-111111111111"
GROUP="CUSTOMER"
ISS="${JWT_ISSUER:-http://dev-jwt:8090}"
AUD="${JWT_AUDIENCE:-fincore-local}"
TTL="3600"

while [ $# -gt 0 ]; do
  case "$1" in
    --sub) SUB="$2"; shift 2 ;;
    --group) GROUP="$2"; shift 2 ;;
    --iss) ISS="$2"; shift 2 ;;
    --aud) AUD="$2"; shift 2 ;;
    --ttl) TTL="$2"; shift 2 ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
  esac
done

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
DEV_JWT_URL="${DEV_JWT_URL:-http://localhost:8090}"

if command -v curl >/dev/null 2>&1 && curl -fsS "${DEV_JWT_URL}/health" >/dev/null 2>&1; then
  RESP="$(curl -fsS "${DEV_JWT_URL}/token?sub=${SUB}&group=${GROUP}&iss=${ISS}&aud=${AUD}&ttl=${TTL}")"
  printf '%s' "$RESP" | sed -n 's/.*"token":"\([^"]*\)".*/\1/p'
  printf '\n'
  exit 0
fi

exec java "${SCRIPT_DIR}/dev-jwt/DevJwtTool.java" mint \
  --sub "$SUB" --group "$GROUP" --iss "$ISS" --aud "$AUD" --ttl "$TTL" \
  --key-dir "${SCRIPT_DIR}/dev-jwt/.keys"
