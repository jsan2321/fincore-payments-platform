package com.fincore.risk.domain.alerts;

/** Alert lifecycle states: OPEN -> IN_REVIEW -> DISMISSED | CONFIRMED. */
public enum AlertStatus {
  OPEN,
  IN_REVIEW,
  DISMISSED,
  CONFIRMED;

  public boolean canTransitionTo(AlertStatus next) {
    return switch (this) {
      case OPEN -> next == IN_REVIEW;
      case IN_REVIEW -> next == DISMISSED || next == CONFIRMED;
      case DISMISSED, CONFIRMED -> false;
    };
  }

  public boolean isTerminal() {
    return this == DISMISSED || this == CONFIRMED;
  }
}
