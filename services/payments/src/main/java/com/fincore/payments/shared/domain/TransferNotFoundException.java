package com.fincore.payments.shared.domain;

public class TransferNotFoundException extends DomainException {
  public TransferNotFoundException(String detail) {
    super(ErrorCode.TRANSFER_NOT_FOUND, detail);
  }
}
