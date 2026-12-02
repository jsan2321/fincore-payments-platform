package com.fincore.risk.domain.alerts;

import java.time.Instant;

/** Alert explanation metadata and content stored on {@link Alert}. */
public record AlertExplanation(
    ExplanationStatus status,
    ExplanationSource source,
    boolean aiGenerated,
    String promptVersion,
    String modelId,
    Instant generatedAt,
    ExplanationContent content) {

  public static AlertExplanation pending() {
    return new AlertExplanation(ExplanationStatus.PENDING, null, false, null, null, null, null);
  }
}
