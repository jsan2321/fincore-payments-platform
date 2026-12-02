package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.scoring.RiskLevel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence port for Risk alerts and explanation/status lifecycle updates. */
public interface AlertRepository {

  Optional<Alert> findById(UUID alertId);

  AlertPage listByStatus(
      AlertStatus status, Optional<RiskLevel> levelFilter, String cursor, int limit);

  void attachExplanation(UUID alertId, AlertExplanation explanation, Instant updatedAt);

  Alert transitionStatus(
      UUID alertId,
      AlertStatus expectedCurrentStatus,
      AlertStatus newStatus,
      long expectedVersion,
      AlertStatusHistoryEntry historyEntry);

  List<Alert> findByDate(LocalDate dateUtc);
}
