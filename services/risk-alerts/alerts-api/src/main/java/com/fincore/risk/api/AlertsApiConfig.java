package com.fincore.risk.api;

import java.util.Map;

/** Environment configuration for {@link AlertsApiHandler}. */
public record AlertsApiConfig(
    String awsRegion,
    String awsEndpointUrl,
    String s3PresignEndpointUrl,
    String reportsBucketName,
    String jwtIssuerUri,
    String jwtAudience,
    String jwksUrl,
    int localPort,
    String aiExplainerMode,
    String bedrockModelId,
    String bedrockRegion,
    String bedrockGuardrailId,
    String bedrockGuardrailVersion,
    int bedrockTimeoutSeconds,
    int bedrockDailyCap) {

  public static AlertsApiConfig fromEnv() {
    return fromMap(System.getenv());
  }

  public static AlertsApiConfig fromMap(Map<String, String> env) {
    String issuer = envOr(env, "JWT_ISSUER_URI", "http://localhost:8090");
    String defaultJwks =
        issuer.endsWith("/") ? issuer + ".well-known/jwks.json" : issuer + "/.well-known/jwks.json";
    String endpointUrl = env.getOrDefault("AWS_ENDPOINT_URL", "");
    String region = envOr(env, "AWS_REGION", "us-east-1");
    return new AlertsApiConfig(
        region,
        endpointUrl,
        envOr(env, "S3_PRESIGN_ENDPOINT_URL", endpointUrl),
        envOr(env, "REPORTS_BUCKET_NAME", "fincore-reports-local"),
        issuer,
        envOr(env, "JWT_AUDIENCE", "fincore-local"),
        envOr(env, "JWT_JWKS_URI", defaultJwks),
        Integer.parseInt(envOr(env, "LOCAL_PORT", "8081")),
        envOr(env, "AI_EXPLAINER_MODE", "STUB"),
        envOr(env, "BEDROCK_MODEL_ID", "amazon.nova-micro-v1:0"),
        envOr(env, "BEDROCK_REGION", region),
        env.getOrDefault("BEDROCK_GUARDRAIL_ID", ""),
        envOr(env, "BEDROCK_GUARDRAIL_VERSION", "DRAFT"),
        Integer.parseInt(envOr(env, "BEDROCK_TIMEOUT_SECONDS", "10")),
        Integer.parseInt(envOr(env, "BEDROCK_DAILY_CAP", "50")));
  }

  private static String envOr(Map<String, String> env, String key, String fallback) {
    String val = env.get(key);
    return (val == null || val.isBlank()) ? fallback : val;
  }
}
