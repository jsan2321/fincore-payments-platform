package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Atomic DynamoDB write boundary. */
public interface RiskTransactionPort {

  /**
   * Atomically writes ProcessedEvent (with attribute_not_exists), RiskAssessment, updated
   * RiskProfile, and optional OPEN Alert.
   *
   * @return {@code true} if committed, {@code false} if eventId was already processed
   */
  boolean commitAssessment(
      UUID eventId,
      Instant processedAt,
      long priorProfileVersion,
      BehaviorProfile updatedProfile,
      RiskAssessment assessment,
      Optional<Alert> alert);

  /** Records ProcessedEvent for skipped DEPOSIT events. */
  boolean markDepositProcessed(UUID eventId, Instant processedAt);
}
