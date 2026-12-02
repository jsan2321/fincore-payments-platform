package com.fincore.risk.domain.ai;

import com.fincore.risk.domain.alerts.ExplanationSource;
import java.util.List;

/** Grounded, non-decisive response returned for an analyst alert Q&amp;A query. */
public record AnalystQaAnswer(
    String answer,
    List<String> citedSignals,
    List<String> suggestedFollowUps,
    String disclaimer,
    ExplanationSource source,
    String promptVersion,
    String modelId) {

  public AnalystQaAnswer {
    citedSignals = citedSignals == null ? List.of() : List.copyOf(citedSignals);
    suggestedFollowUps = suggestedFollowUps == null ? List.of() : List.copyOf(suggestedFollowUps);
  }
}
