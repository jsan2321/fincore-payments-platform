package com.fincore.payments.shared.domain;

public class SameAccountException extends DomainException {
  public SameAccountException(String detail) {
    super(ErrorCode.SAME_ACCOUNT, detail);
  }
}
