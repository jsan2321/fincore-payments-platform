package com.fincore.payments.outbox.application;

import com.fincore.payments.config.OutboxProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Purges PUBLISHED outbox rows older than 7 days (FR-PAY-065). */
@Component
public class OutboxPurgeJob {

  private static final Logger log = LoggerFactory.getLogger(OutboxPurgeJob.class);

  private final OutboxRepository outboxRepository;
  private final OutboxProperties properties;

  public OutboxPurgeJob(OutboxRepository outboxRepository, OutboxProperties properties) {
    this.outboxRepository = outboxRepository;
    this.properties = properties;
  }

  @Scheduled(cron = "${fincore.outbox.purge-cron:0 15 3 * * *}")
  @Transactional
  public void purge() {
    int totalDeleted = 0;
    int batchDeleted;
    do {
      batchDeleted =
          outboxRepository.purgePublishedOlderThanDays(properties.publishedRetentionDays());
      totalDeleted += batchDeleted;
    } while (batchDeleted > 0);
    if (totalDeleted > 0) {
      log.info("Purged published outbox rows count={}", totalDeleted);
    }
  }
}
