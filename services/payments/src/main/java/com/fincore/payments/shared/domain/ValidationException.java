package com.fincore.payments.shared.domain;

public class ValidationException extends DomainException {
  public ValidationException(String detail) {
    super(ErrorCode.VALIDATION_ERROR, detail);
  }
}
