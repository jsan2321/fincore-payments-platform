package com.fincore.payments.shared.domain;

public class AccountNotActiveException extends DomainException {
  public AccountNotActiveException(String detail) {
    super(ErrorCode.ACCOUNT_NOT_ACTIVE, detail);
  }
}
