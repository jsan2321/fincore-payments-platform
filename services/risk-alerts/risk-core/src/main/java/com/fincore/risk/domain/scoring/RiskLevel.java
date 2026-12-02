package com.fincore.risk.domain.scoring;

/** Deterministic risk classification levels. */
public enum RiskLevel {
  LOW,
  MEDIUM,
  HIGH;

  public static RiskLevel fromScore(int score, RiskConfig config) {
    if (score >= config.levelHighMin()) {
      return HIGH;
    }
    if (score >= config.levelMediumMin()) {
      return MEDIUM;
    }
    return LOW;
  }
}
