package com.fincore.payments.shared.domain;

public class ForbiddenOperationException extends DomainException {
  public ForbiddenOperationException(String detail) {
    super(ErrorCode.FORBIDDEN, detail);
  }
}
