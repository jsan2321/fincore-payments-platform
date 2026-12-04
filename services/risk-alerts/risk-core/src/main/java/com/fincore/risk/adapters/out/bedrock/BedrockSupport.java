package com.fincore.risk.adapters.out.bedrock;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ConversationRole;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.GuardrailConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.InferenceConfiguration;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.SystemContentBlock;

/** Shared Bedrock Converse transport builder and non-decisive policy validation helpers. */
final class BedrockSupport {

  private static final List<String> FORBIDDEN_PHRASES =
      List.of(
          "is fraud",
          "is fraudulent",
          "confirmed fraud",
          "block this account",
          "block the account",
          "freeze immediately");

  private BedrockSupport() {}

  static ConverseTransport sdkTransport(
      String region,
      String modelId,
      String guardrailId,
      String guardrailVersion,
      int timeoutSeconds) {
    Duration timeout = Duration.ofSeconds(Math.max(1, timeoutSeconds));
    BedrockRuntimeClient client =
        BedrockRuntimeClient.builder()
            .region(Region.of(region))
            .credentialsProvider(DefaultCredentialsProvider.create())
            .httpClientBuilder(
                UrlConnectionHttpClient.builder().connectionTimeout(timeout).socketTimeout(timeout))
            .overrideConfiguration(
                ClientOverrideConfiguration.builder().apiCallAttemptTimeout(timeout).build())
            .build();

    return (systemPrompt, userPrompt) -> {
      ConverseRequest.Builder req =
          ConverseRequest.builder()
              .modelId(modelId)
              .system(SystemContentBlock.fromText(systemPrompt))
              .messages(
                  Message.builder()
                      .role(ConversationRole.USER)
                      .content(ContentBlock.fromText(userPrompt))
                      .build())
              .inferenceConfig(
                  InferenceConfiguration.builder().temperature(0.0f).maxTokens(600).build());

      if (guardrailId != null && !guardrailId.isBlank()) {
        req.guardrailConfig(
            GuardrailConfiguration.builder()
                .guardrailIdentifier(guardrailId)
                .guardrailVersion(
                    (guardrailVersion == null || guardrailVersion.isBlank())
                        ? "DRAFT"
                        : guardrailVersion)
                .build());
      }

      ConverseResponse resp = client.converse(req.build());
      return resp.output().message().content().stream()
          .map(ContentBlock::text)
          .filter(text -> text != null && !text.isBlank())
          .findFirst()
          .orElse("");
    };
  }

  static String stripMarkdownFences(String rawText) {
    if (rawText == null) {
      return "";
    }
    String text = rawText.trim();
    int openFence = text.indexOf("```");
    if (openFence >= 0) {
      int lineAfterOpen = text.indexOf('\n', openFence);
      int closeFence = text.lastIndexOf("```");
      if (lineAfterOpen > openFence && closeFence > lineAfterOpen) {
        text = text.substring(lineAfterOpen + 1, closeFence).trim();
      }
    }
    int firstBrace = text.indexOf('{');
    int lastBrace = text.lastIndexOf('}');
    if (firstBrace >= 0 && lastBrace > firstBrace) {
      return text.substring(firstBrace, lastBrace + 1).trim();
    }
    return text;
  }

  static void assertNoForbiddenPhrases(String combinedText) {
    String lower = combinedText.toLowerCase(Locale.ROOT);
    for (String forbidden : FORBIDDEN_PHRASES) {
      if (lower.contains(forbidden)) {
        throw new IllegalArgumentException("Forbidden decisive phrase detected: " + forbidden);
      }
    }
  }
}
