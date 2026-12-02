package com.fincore.risk.domain.alerts;

/** Human-readable explanation for a single triggered risk indicator. */
public record IndicatorExplanation(String indicator, String explanation) {}
