package com.fincore.risk.api.web.dto;

import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.alerts.ExplanationSource;
import java.util.List;
import java.util.UUID;

/** Response payload returned by {@code POST /v1/alerts/{id}/ask}. */
public record AskAlertResponse(
    UUID alertId,
    String answer,
    List<String> citedSignals,
    List<String> suggestedFollowUps,
    String disclaimer,
    String source,
    boolean aiGenerated,
    String promptVersion,
    String modelId) {

  public static AskAlertResponse from(UUID alertId, AnalystQaAnswer result) {
    return new AskAlertResponse(
        alertId,
        result.answer(),
        result.citedSignals(),
        result.suggestedFollowUps(),
        result.disclaimer(),
        result.source().name(),
        result.source() == ExplanationSource.BEDROCK,
        result.promptVersion(),
        result.modelId());
  }
}
