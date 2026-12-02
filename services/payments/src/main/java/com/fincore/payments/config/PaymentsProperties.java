package com.fincore.payments.config;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fincore.payments")
public record PaymentsProperties(
    BigDecimal maxTransferAmount, int maxAccountsPerCustomer, TxRetry txRetry) {
  public record TxRetry(int maxAttempts) {}
}
