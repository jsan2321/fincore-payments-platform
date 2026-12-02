package com.fincore.payments.outbox.application;

import com.fincore.payments.config.OutboxProperties;
import com.fincore.payments.outbox.domain.OutboxEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Polls {@code PENDING} outbox rows via {@code FOR UPDATE SKIP LOCKED} and publishes to SQS
 * (FR-PAY-061..064, NFR-PERF-002, NFR-REL-003).
 */
@Service
public class OutboxRelayService {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelayService.class);

  private final OutboxRepository outboxRepository;
  private final EventPublisher eventPublisher;
  private final OutboxProperties properties;
  private final ObjectMapper objectMapper;
  private final Counter failedCounter;

  public OutboxRelayService(
      OutboxRepository outboxRepository,
      EventPublisher eventPublisher,
      OutboxProperties properties,
      ObjectMapper objectMapper,
      MeterRegistry meterRegistry) {
    this.outboxRepository = outboxRepository;
    this.eventPublisher = eventPublisher;
    this.properties = properties;
    this.objectMapper = objectMapper;
    this.failedCounter =
        Counter.builder("fincore.outbox.failed")
            .tag("service", "payments-service")
            .register(meterRegistry);

    Gauge.builder("fincore.outbox.pending.count", outboxRepository, r -> r.countByStatus("PENDING"))
        .tag("service", "payments-service")
        .register(meterRegistry);
    Gauge.builder(
            "fincore.outbox.pending.oldest_age_seconds",
            outboxRepository,
            OutboxRepository::oldestPendingAgeSeconds)
        .tag("service", "payments-service")
        .register(meterRegistry);
    Gauge.builder("fincore.outbox.failed.count", outboxRepository, r -> r.countByStatus("FAILED"))
        .tag("service", "payments-service")
        .register(meterRegistry);
  }

  @Scheduled(fixedDelayString = "${fincore.outbox.poll-interval-ms:500}")
  public void scheduledPoll() {
    if (!properties.enabled()) {
      return;
    }
    relayOnce();
  }

  @Transactional
  public int relayOnce() {
    List<OutboxEvent> batch = outboxRepository.claimPendingBatch(properties.batchSize());
    if (batch.isEmpty()) {
      return 0;
    }

    Set<Long> failedIds = eventPublisher.publishBatch(batch);
    Instant now = Instant.now();
    int published = 0;

    for (OutboxEvent event : batch) {
      String correlationId = extractCorrelationId(event.payloadJson());
      MDC.put("eventId", event.eventId().toString());
      if (correlationId != null) {
        MDC.put("correlationId", correlationId);
      }
      try {
        if (!failedIds.contains(event.id())) {
          outboxRepository.markPublished(event.id(), now);
          published++;
          log.info("Outbox event published eventType={}", event.eventType());
        } else {
          int nextAttemptCount = event.attempts() + 1;
          if (nextAttemptCount >= properties.maxAttempts()) {
            outboxRepository.markFailed(event.id(), nextAttemptCount);
            failedCounter.increment();
            log.error(
                "Outbox event permanently failed after attempts={} eventType={}",
                nextAttemptCount,
                event.eventType());
          } else {
            long delaySeconds = computeBackoffSeconds(nextAttemptCount);
            outboxRepository.markForRetry(
                event.id(), nextAttemptCount, now.plusSeconds(delaySeconds));
            log.warn(
                "Outbox publish failed; scheduled retry attempt={} delaySeconds={}",
                nextAttemptCount,
                delaySeconds);
          }
        }
      } finally {
        MDC.remove("eventId");
        MDC.remove("correlationId");
      }
    }
    return published;
  }

  long computeBackoffSeconds(int attempts) {
    long shift = Math.min(attempts - 1, 20);
    long backoff = properties.baseBackoffSeconds() * (1L << shift);
    return Math.min(backoff, properties.maxBackoffSeconds());
  }

  private String extractCorrelationId(String payloadJson) {
    try {
      JsonNode node = objectMapper.readTree(payloadJson);
      JsonNode corr = node.get("correlationId");
      return corr != null && !corr.isNull() ? corr.asText() : null;
    } catch (Exception ex) {
      return null;
    }
  }
}
