package com.fincore.payments.outbox.application;

import com.fincore.payments.outbox.domain.OutboxEvent;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class OutboxEventStub implements OutboxRepository {
  @Override
  public void insertPending(UUID eventId, String eventType, String payloadJson, Instant now) {}

  @Override
  public List<OutboxEvent> claimPendingBatch(int batchSize) {
    return List.of();
  }

  @Override
  public void markPublished(long id, Instant publishedAt) {}

  @Override
  public void markForRetry(long id, int attempts, Instant nextAttemptAt) {}

  @Override
  public void markFailed(long id, int attempts) {}

  @Override
  public long countByStatus(String status) {
    return 0;
  }

  @Override
  public double oldestPendingAgeSeconds() {
    return 0;
  }

  @Override
  public int purgePublishedOlderThanDays(int retentionDays) {
    return 0;
  }
}
