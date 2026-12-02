package com.fincore.risk.api.web.dto;

import java.time.Instant;
import java.util.List;

/** Deterministic risk assessment summary nested inside {@link AlertDetailResponse}. */
public record AssessmentSummary(
    String ruleSetVersion, List<IndicatorView> indicators, Instant assessedAt) {}
