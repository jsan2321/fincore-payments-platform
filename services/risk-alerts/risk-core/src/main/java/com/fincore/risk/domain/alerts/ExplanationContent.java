package com.fincore.risk.domain.alerts;

import java.util.List;

/** Structured explanation JSON content conforming to prompt output.schema.json. */
public record ExplanationContent(
    String summary,
    List<IndicatorExplanation> indicatorExplanations,
    List<String> suggestedReviewSteps,
    String disclaimer) {

  public ExplanationContent {
    indicatorExplanations =
        indicatorExplanations == null ? List.of() : List.copyOf(indicatorExplanations);
    suggestedReviewSteps =
        suggestedReviewSteps == null ? List.of() : List.copyOf(suggestedReviewSteps);
  }
}
