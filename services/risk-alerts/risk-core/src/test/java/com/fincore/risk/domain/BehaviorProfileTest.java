package com.fincore.risk.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BehaviorProfileTest {

  @Test
  void welfordStatsAndBoundedCollectionsWork() {
    BehaviorProfile profile = BehaviorProfile.empty("acc-1");
    Instant base = Instant.parse("2026-12-01T10:00:00Z");

    BigDecimal[] amounts = {
      new BigDecimal("100.00"),
      new BigDecimal("200.00"),
      new BigDecimal("300.00"),
      new BigDecimal("400.00"),
      new BigDecimal("500.00")
    };
    UUID dest = UUID.fromString("20000001-0000-4000-8000-000000000001");

    for (int i = 0; i < amounts.length; i++) {
      profile = profile.applyTransfer(dest, amounts[i], base.plusSeconds(i * 60L));
    }

    assertThat(profile.transferCount()).isEqualTo(5L);
    assertThat(profile.amountMean()).isEqualByComparingTo("300.00");
    // Sample variance of {100,200,300,400,500} = 25000 -> sample stddev ~ 158.113883
    assertThat(profile.sampleStdDev().doubleValue())
        .isCloseTo(158.113883, org.assertj.core.data.Offset.offset(0.001));
    assertThat(profile.knownDestinations()).containsExactly(dest);

    for (int i = 0; i < 205; i++) {
      UUID uniqueDest = UUID.randomUUID();
      profile = profile.applyTransfer(uniqueDest, BigDecimal.TEN, base.plusSeconds(1000L + i));
    }
    assertThat(profile.recentTimestamps()).hasSize(BehaviorProfile.MAX_RECENT_TIMESTAMPS);
    assertThat(profile.knownDestinations()).hasSize(BehaviorProfile.MAX_KNOWN_DESTINATIONS);
    assertThat(profile.knownDestinations()).doesNotContain(dest);
  }

  @Test
  void alertStatusLifecycleEnforcesAllowedTransitions() {
    assertThat(AlertStatus.OPEN.canTransitionTo(AlertStatus.IN_REVIEW)).isTrue();
    assertThat(AlertStatus.OPEN.canTransitionTo(AlertStatus.CONFIRMED)).isFalse();
    assertThat(AlertStatus.IN_REVIEW.canTransitionTo(AlertStatus.DISMISSED)).isTrue();
    assertThat(AlertStatus.IN_REVIEW.canTransitionTo(AlertStatus.CONFIRMED)).isTrue();
    assertThat(AlertStatus.DISMISSED.canTransitionTo(AlertStatus.IN_REVIEW)).isFalse();
    assertThat(AlertStatus.CONFIRMED.isTerminal()).isTrue();
  }
}
