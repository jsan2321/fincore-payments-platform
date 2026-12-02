package com.fincore.payments.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fincore.outbox")
public record OutboxProperties(
    boolean enabled,
    long pollIntervalMs,
    int batchSize,
    int maxAttempts,
    long baseBackoffSeconds,
    long maxBackoffSeconds,
    int publishedRetentionDays,
    Queues queues) {
  public record Queues(String paymentsToRisk) {}
}
