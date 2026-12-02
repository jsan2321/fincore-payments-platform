package com.fincore.risk.adapters.out.bedrock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;
import com.fincore.risk.domain.alerts.ExplanationContent;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;
import com.fincore.risk.domain.ports.AiExplainer;
import com.fincore.risk.domain.ports.DailyCapPort;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bedrock Converse API adapter with daily quota enforcement, guardrail config, 1 retry, schema
 * validation, and {@link StubExplainer} template fallback.
 */
public class BedrockExplainer implements AiExplainer {

  private static final Logger log = LoggerFactory.getLogger(BedrockExplainer.class);
  private static final int MAX_ATTEMPTS = 2;

  private final String modelId;
  private final int dailyCap;
  private final PromptBundle promptBundle;
  private final ObjectMapper objectMapper;
  private final ExplanationValidator validator;
  private final DailyCapPort dailyCapPort;
  private final ConverseTransport transport;
  private final StubExplainer fallbackExplainer;
  private final Clock clock;

  public BedrockExplainer(
      String region,
      String modelId,
      String guardrailId,
      String guardrailVersion,
      int timeoutSeconds,
      int dailyCap,
      PromptBundle promptBundle,
      ObjectMapper objectMapper,
      DailyCapPort dailyCapPort,
      Clock clock) {
    this(
        modelId,
        dailyCap,
        promptBundle,
        objectMapper,
        dailyCapPort,
        BedrockSupport.sdkTransport(region, modelId, guardrailId, guardrailVersion, timeoutSeconds),
        clock);
  }

  public BedrockExplainer(
      String modelId,
      int dailyCap,
      PromptBundle promptBundle,
      ObjectMapper objectMapper,
      DailyCapPort dailyCapPort,
      ConverseTransport transport,
      Clock clock) {
    this.modelId = modelId;
    this.dailyCap = dailyCap;
    this.promptBundle = promptBundle;
    this.objectMapper = objectMapper;
    this.validator = new ExplanationValidator(objectMapper, promptBundle.outputSchemaJson());
    this.dailyCapPort = dailyCapPort;
    this.transport = transport;
    this.fallbackExplainer = new StubExplainer(true);
    this.clock = clock;
  }

  @Override
  public ExplanationResult explain(AiExplanationInput input) {
    LocalDate todayUtc = LocalDate.now(clock);
    if (!dailyCapPort.tryConsumeQuota(todayUtc, dailyCap)) {
      log.warn("metric=fincore.ai.explanation.fallback reason=CAP_REACHED cap={}", dailyCap);
      return fallbackExplainer.explain(input);
    }

    String userPrompt = PromptLoader.renderUserPrompt(promptBundle, input, objectMapper);
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      try {
        String raw = transport.converse(promptBundle.systemPrompt(), userPrompt);
        ExplanationContent validated = validator.parseAndValidate(raw, input);
        return new ExplanationResult(
            ExplanationStatus.READY,
            ExplanationSource.BEDROCK,
            promptBundle.version(),
            modelId,
            validated);
      } catch (RuntimeException ex) {
        log.warn(
            "Bedrock explanation attempt {}/{} failed for modelId={}: {}",
            attempt,
            MAX_ATTEMPTS,
            modelId,
            ex.getMessage());
      }
    }

    log.warn("metric=fincore.ai.explanation.fallback reason=BEDROCK_ERROR_OR_INVALID_JSON");
    return fallbackExplainer.explain(input);
  }
}
