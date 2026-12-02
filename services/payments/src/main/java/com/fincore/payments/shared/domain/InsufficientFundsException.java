package com.fincore.payments.shared.domain;

public class InsufficientFundsException extends DomainException {
  public InsufficientFundsException(String detail) {
    super(ErrorCode.INSUFFICIENT_FUNDS, detail);
  }
}
