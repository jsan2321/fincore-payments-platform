package com.fincore.risk.domain.ai;

import com.fincore.risk.domain.alerts.ExplanationContent;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;

/** Result returned by {@link com.fincore.risk.domain.ports.AiExplainer}. */
public record ExplanationResult(
    ExplanationStatus status,
    ExplanationSource source,
    String promptVersion,
    String modelId,
    ExplanationContent content) {}
