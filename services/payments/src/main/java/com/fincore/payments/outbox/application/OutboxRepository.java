package com.fincore.payments.outbox.application;

import com.fincore.payments.outbox.domain.OutboxEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository {

  void insertPending(UUID eventId, String eventType, String payloadJson, Instant now);

  List<OutboxEvent> claimPendingBatch(int batchSize);

  void markPublished(long id, Instant publishedAt);

  void markForRetry(long id, int attempts, Instant nextAttemptAt);

  void markFailed(long id, int attempts);

  long countByStatus(String status);

  double oldestPendingAgeSeconds();

  int purgePublishedOlderThanDays(int retentionDays);
}
