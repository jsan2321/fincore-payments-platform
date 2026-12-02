package com.fincore.payments.shared.domain;

public class IdempotencyKeyMissingException extends DomainException {
  public IdempotencyKeyMissingException(String detail) {
    super(ErrorCode.IDEMPOTENCY_KEY_MISSING, detail);
  }
}
