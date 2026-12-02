package com.fincore.risk.domain.scoring;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Bounded per-account behavior baseline maintained with Welford's online algorithm. */
public record BehaviorProfile(
    String accountId,
    long transferCount,
    BigDecimal amountMean,
    BigDecimal amountM2,
    List<Instant> recentTimestamps,
    List<UUID> knownDestinations,
    Instant lastTransferAt,
    long version) {

  public static final int MAX_RECENT_TIMESTAMPS = 20;
  public static final int MAX_KNOWN_DESTINATIONS = 200;

  public BehaviorProfile {
    recentTimestamps = recentTimestamps == null ? List.of() : List.copyOf(recentTimestamps);
    knownDestinations = knownDestinations == null ? List.of() : List.copyOf(knownDestinations);
  }

  public static BehaviorProfile empty(String accountId) {
    return new BehaviorProfile(
        accountId, 0L, BigDecimal.ZERO, BigDecimal.ZERO, List.of(), List.of(), null, 0L);
  }

  /** Computes sample standard deviation sqrt(M2 / (n - 1)) for n >= 2, or ZERO otherwise. */
  public BigDecimal sampleStdDev() {
    if (transferCount < 2 || amountM2 == null || amountM2.compareTo(BigDecimal.ZERO) <= 0) {
      return BigDecimal.ZERO;
    }
    BigDecimal variance =
        amountM2.divide(BigDecimal.valueOf(transferCount - 1), MathContext.DECIMAL64);
    return variance.sqrt(MathContext.DECIMAL64);
  }

  /** Applies one completed transfer to produce the post-transfer immutable profile. */
  public BehaviorProfile applyTransfer(
      UUID destinationAccountId, BigDecimal amount, Instant completedAt) {
    long nextCount = transferCount + 1;
    BigDecimal delta = amount.subtract(amountMean);
    BigDecimal nextMean =
        amountMean.add(delta.divide(BigDecimal.valueOf(nextCount), MathContext.DECIMAL64));
    BigDecimal delta2 = amount.subtract(nextMean);
    BigDecimal nextM2 =
        amountM2.add(delta.multiply(delta2, MathContext.DECIMAL64), MathContext.DECIMAL64);

    List<Instant> nextTimestamps = new ArrayList<>(recentTimestamps);
    nextTimestamps.add(completedAt);
    while (nextTimestamps.size() > MAX_RECENT_TIMESTAMPS) {
      nextTimestamps.remove(0);
    }

    List<UUID> nextDestinations = new ArrayList<>(knownDestinations);
    if (!nextDestinations.contains(destinationAccountId)) {
      nextDestinations.add(destinationAccountId);
      while (nextDestinations.size() > MAX_KNOWN_DESTINATIONS) {
        nextDestinations.remove(0);
      }
    }

    return new BehaviorProfile(
        accountId,
        nextCount,
        nextMean,
        nextM2,
        nextTimestamps,
        nextDestinations,
        completedAt,
        version + 1);
  }
}
