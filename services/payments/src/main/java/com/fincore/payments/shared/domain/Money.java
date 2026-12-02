package com.fincore.payments.shared.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable monetary value in PEN with strict 2-decimal precision (CON-02, FR-PAY-034).
 *
 * <p>Rejects amounts with more than 2 decimal places instead of rounding silently.
 */
public record Money(BigDecimal amount) implements Comparable<Money> {

  public static final BigDecimal MIN_POSITIVE = new BigDecimal("0.01");

  public Money {
    Objects.requireNonNull(amount, "amount must not be null");
    if (amount.stripTrailingZeros().scale() > 2) {
      throw new ValidationException("Amount must have at most 2 decimal places");
    }
    amount = amount.setScale(2, RoundingMode.UNNECESSARY);
  }

  public static Money of(BigDecimal value) {
    return new Money(value);
  }

  public static Money parsePositive(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new ValidationException("Amount is required");
    }
    BigDecimal parsed;
    try {
      parsed = new BigDecimal(raw.trim());
    } catch (NumberFormatException ex) {
      throw new ValidationException("Amount must be a valid decimal string");
    }
    if (parsed.stripTrailingZeros().scale() > 2) {
      throw new ValidationException("Amount must have at most 2 decimal places");
    }
    if (parsed.compareTo(MIN_POSITIVE) < 0) {
      throw new ValidationException("Amount must be at least 0.01");
    }
    return new Money(parsed);
  }

  public static String format(BigDecimal value) {
    if (value == null) {
      return "0.00";
    }
    return value.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
  }

  public boolean isGreaterThan(Money other) {
    return this.amount.compareTo(other.amount) > 0;
  }

  public String formatted() {
    return amount.toPlainString();
  }

  @Override
  public int compareTo(Money other) {
    return this.amount.compareTo(other.amount);
  }
}
