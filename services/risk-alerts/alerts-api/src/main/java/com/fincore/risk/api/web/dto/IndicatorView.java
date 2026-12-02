package com.fincore.risk.api.web.dto;

/** Triggered risk indicator view returned inside {@link AssessmentSummary}. */
public record IndicatorView(String code, int points, String detail) {}
