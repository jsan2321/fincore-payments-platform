package com.fincore.payments.shared.domain;

public class AccountNotFoundException extends DomainException {
  public AccountNotFoundException(String detail) {
    super(ErrorCode.ACCOUNT_NOT_FOUND, detail);
  }
}
