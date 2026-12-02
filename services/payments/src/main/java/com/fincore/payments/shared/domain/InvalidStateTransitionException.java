package com.fincore.payments.shared.domain;

public class InvalidStateTransitionException extends DomainException {
  public InvalidStateTransitionException(String detail) {
    super(ErrorCode.INVALID_STATE_TRANSITION, detail);
  }
}
