package com.fincore.payments.transfers.domain;

import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.shared.domain.DomainException;
import com.fincore.payments.shared.domain.Money;
import java.math.BigDecimal;
import java.util.UUID;

/** Pure domain validator for transfers and deposits. */
public final class TransferValidator {

  public static final UUID TREASURY_ACCOUNT_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000001");

  private TransferValidator() {}

  public static ValidatedAmount validateAmountAndCurrency(
      String rawAmount, String rawCurrency, BigDecimal maxTransferAmount, boolean enforceMaxLimit) {
    Currency currency = Currency.parse(rawCurrency);
    Money money = Money.parsePositive(rawAmount);
    if (enforceMaxLimit && money.amount().compareTo(maxTransferAmount) > 0) {
      throw DomainException.limitExceeded(
          "Transfer amount exceeds maximum allowed (" + Money.format(maxTransferAmount) + " PEN)");
    }
    return new ValidatedAmount(money, currency);
  }

  public static String validateReference(String reference) {
    if (reference == null) {
      return null;
    }
    String trimmed = reference.trim();
    if (trimmed.length() > 140) {
      throw DomainException.validation("Reference must be at most 140 characters");
    }
    return trimmed.isEmpty() ? null : trimmed;
  }

  public record ValidatedAmount(Money money, Currency currency) {}
}
