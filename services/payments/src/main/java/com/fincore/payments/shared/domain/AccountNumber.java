package com.fincore.payments.shared.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/** Value object for FinCore account numbers ({@code FC} + 10 digits) with log masking. */
public record AccountNumber(String value) {

  private static final Pattern FORMAT = Pattern.compile("^FC\\d{10}$");

  public AccountNumber {
    Objects.requireNonNull(value, "accountNumber must not be null");
    if (!FORMAT.matcher(value).matches()) {
      throw new ValidationException("Account number must match FC followed by 10 digits");
    }
  }

  /** Masks account number for logs per NFR-SEC-006 (e.g., {@code FC********42}). */
  public static String mask(String accountNumber) {
    if (accountNumber == null || accountNumber.length() < 4) {
      return "FC**********";
    }
    return "FC********" + accountNumber.substring(accountNumber.length() - 2);
  }

  public String masked() {
    return mask(value);
  }
}
