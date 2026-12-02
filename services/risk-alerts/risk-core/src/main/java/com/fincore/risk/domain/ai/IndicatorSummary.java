package com.fincore.risk.domain.ai;

/** Sanitized indicator summary without account or transfer identifiers. */
public record IndicatorSummary(String code, int points, String detail) {}
