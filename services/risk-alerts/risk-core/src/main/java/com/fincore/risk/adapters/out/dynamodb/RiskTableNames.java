package com.fincore.risk.adapters.out.dynamodb;

/** Configurable DynamoDB table names matching local Floci bootstrap and Terraform outputs. */
public record RiskTableNames(
    String riskProfile,
    String processedEvent,
    String riskAssessment,
    String alert,
    String trustedBeneficiary,
    String aiUsageCounter) {

  public static RiskTableNames defaults() {
    return new RiskTableNames(
        "RiskProfile",
        "ProcessedEvent",
        "RiskAssessment",
        "Alert",
        "TrustedBeneficiary",
        "AiUsageCounter");
  }
}
