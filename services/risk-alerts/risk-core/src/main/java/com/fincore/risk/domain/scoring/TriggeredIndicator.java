package com.fincore.risk.domain.scoring;

/** Single rule trigger captured on a {@link RiskAssessment}. */
public record TriggeredIndicator(IndicatorCode code, int points, String detail) {}
