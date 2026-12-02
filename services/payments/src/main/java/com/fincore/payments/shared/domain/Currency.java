package com.fincore.payments.shared.domain;

import java.util.Locale;

/** Single supported currency for FinCore MVP (CON-02, FR-PAY-021). */
public enum Currency {
  PEN;

  public static Currency parse(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new ValidationException("Currency is required");
    }
    if (!"PEN".equals(raw.trim().toUpperCase(Locale.ROOT))) {
      throw new CurrencyNotSupportedException("Only PEN currency is supported");
    }
    return PEN;
  }
}
