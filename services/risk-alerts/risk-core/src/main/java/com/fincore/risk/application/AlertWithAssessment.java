package com.fincore.risk.application;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.scoring.RiskAssessment;
import java.util.Optional;

/** Combined alert and risk assessment returned by {@code GET /v1/alerts/{id}}. */
public record AlertWithAssessment(Alert alert, Optional<RiskAssessment> assessment) {}
