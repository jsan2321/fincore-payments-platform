package com.fincore.payments.shared.domain;

public class CurrencyNotSupportedException extends DomainException {
  public CurrencyNotSupportedException(String detail) {
    super(ErrorCode.CURRENCY_NOT_SUPPORTED, detail);
  }
}
