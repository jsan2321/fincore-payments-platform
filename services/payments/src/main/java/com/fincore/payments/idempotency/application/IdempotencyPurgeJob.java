package com.fincore.payments.idempotency.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Purges idempotency records older than configured retention (default 24h). */
@Component
public class IdempotencyPurgeJob {

  private static final Logger log = LoggerFactory.getLogger(IdempotencyPurgeJob.class);

  private final IdempotencyService idempotencyService;
  private final int retentionHours;

  public IdempotencyPurgeJob(
      IdempotencyService idempotencyService,
      @Value("${fincore.idempotency.retention-hours:24}") int retentionHours) {
    this.idempotencyService = idempotencyService;
    this.retentionHours = retentionHours;
  }

  @Scheduled(cron = "${fincore.idempotency.purge-cron:0 0 * * * *}")
  public void purge() {
    int totalDeleted = 0;
    int batchDeleted;
    do {
      batchDeleted = idempotencyService.purgeExpired(retentionHours);
      totalDeleted += batchDeleted;
    } while (batchDeleted > 0);
    if (totalDeleted > 0) {
      log.info("Purged expired idempotency records count={}", totalDeleted);
    }
  }
}
