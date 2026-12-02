package com.fincore.payments.shared.domain;

import java.util.Locale;

/** Single supported currency for FinCore MVP. */
public enum Currency {
  PEN;

  public static Currency parse(String raw) {
    if (raw == null || raw.isBlank()) {
      throw DomainException.validation("Currency is required");
    }
    if (!"PEN".equals(raw.trim().toUpperCase(Locale.ROOT))) {
      throw DomainException.currencyNotSupported("Only PEN currency is supported");
    }
    return PEN;
  }
}
