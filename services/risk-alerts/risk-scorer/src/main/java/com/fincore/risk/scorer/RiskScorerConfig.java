package com.fincore.risk.scorer;

import com.fincore.risk.domain.scoring.RiskConfig;
import java.math.BigDecimal;
import java.util.Map;

/** Externalized environment configuration for {@link RiskScorerHandler}. */
public record RiskScorerConfig(
    String awsRegion,
    String awsEndpointUrl,
    String queueUrl,
    String aiExplainerMode,
    String bedrockModelId,
    String bedrockRegion,
    String bedrockGuardrailId,
    String bedrockGuardrailVersion,
    int bedrockTimeoutSeconds,
    int bedrockDailyCap,
    RiskConfig riskConfig) {

  public static RiskScorerConfig fromEnv() {
    return fromMap(System.getenv());
  }

  public static RiskScorerConfig fromMap(Map<String, String> env) {
    RiskConfig defaults = RiskConfig.defaults();
    RiskConfig riskConfig =
        new RiskConfig(
            envOr(env, "RISK_RULESET_VERSION", defaults.ruleSetVersion()),
            intOr(env, "RISK_WEIGHT_UNUSUAL_AMOUNT", defaults.weightUnusualAmount()),
            intOr(env, "RISK_WEIGHT_LARGE_AMOUNT", defaults.weightLargeAmount()),
            intOr(env, "RISK_WEIGHT_HIGH_FREQUENCY", defaults.weightHighFrequency()),
            intOr(env, "RISK_WEIGHT_NEW_BENEFICIARY", defaults.weightNewBeneficiary()),
            intOr(env, "RISK_WEIGHT_ODD_HOURS", defaults.weightOddHours()),
            decimalOr(env, "RISK_LARGE_AMOUNT_THRESHOLD", defaults.largeAmountThreshold()),
            intOr(env, "RISK_COLD_START_MIN_TRANSFERS", defaults.coldStartMinTransfers()),
            intOr(env, "RISK_HIGH_FREQUENCY_COUNT", defaults.highFrequencyCount()),
            intOr(env, "RISK_HIGH_FREQUENCY_WINDOW_MINUTES", defaults.highFrequencyWindowMinutes()),
            defaults.oddHoursStartInclusive(),
            defaults.oddHoursEndInclusive(),
            intOr(env, "RISK_LEVEL_MEDIUM_MIN", defaults.levelMediumMin()),
            intOr(env, "RISK_LEVEL_HIGH_MIN", defaults.levelHighMin()),
            intOr(env, "RISK_ALERT_THRESHOLD", defaults.alertThreshold()));

    String region = envOr(env, "AWS_REGION", "us-east-1");
    return new RiskScorerConfig(
        region,
        env.getOrDefault("AWS_ENDPOINT_URL", ""),
        envOr(
            env,
            "SQS_PAYMENTS_TO_RISK_URL",
            "http://localhost:4566/000000000000/q-payments-to-risk"),
        envOr(env, "AI_EXPLAINER_MODE", "STUB"),
        envOr(env, "BEDROCK_MODEL_ID", "amazon.nova-micro-v1:0"),
        envOr(env, "BEDROCK_REGION", region),
        env.getOrDefault("BEDROCK_GUARDRAIL_ID", ""),
        envOr(env, "BEDROCK_GUARDRAIL_VERSION", "DRAFT"),
        intOr(env, "BEDROCK_TIMEOUT_SECONDS", 10),
        intOr(env, "BEDROCK_DAILY_CAP", 50),
        riskConfig);
  }

  private static String envOr(Map<String, String> env, String key, String fallback) {
    String val = env.get(key);
    return (val == null || val.isBlank()) ? fallback : val;
  }

  private static int intOr(Map<String, String> env, String key, int fallback) {
    String val = env.get(key);
    return (val == null || val.isBlank()) ? fallback : Integer.parseInt(val);
  }

  private static BigDecimal decimalOr(Map<String, String> env, String key, BigDecimal fallback) {
    String val = env.get(key);
    return (val == null || val.isBlank()) ? fallback : new BigDecimal(val);
  }
}
