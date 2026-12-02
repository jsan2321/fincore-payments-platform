package com.fincore.risk.adapters.out.bedrock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.ai.AnalystQaInput;
import com.fincore.risk.domain.ports.AnalystQaPort;
import com.fincore.risk.domain.ports.DailyCapPort;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bedrock Converse API adapter for grounded analyst Q&amp;A with daily quota cap, guardrail
 * attachment, single retry, JSON schema validation, and {@link StubAnalystQa} fallback.
 */
public class BedrockAnalystQa implements AnalystQaPort {

  private static final Logger log = LoggerFactory.getLogger(BedrockAnalystQa.class);
  private static final int MAX_ATTEMPTS = 2;

  private final String modelId;
  private final int dailyCap;
  private final PromptBundle promptBundle;
  private final ObjectMapper objectMapper;
  private final AnalystQaValidator validator;
  private final DailyCapPort dailyCapPort;
  private final ConverseTransport transport;
  private final StubAnalystQa fallbackQa;
  private final Clock clock;

  public BedrockAnalystQa(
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

  public BedrockAnalystQa(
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
    this.validator = new AnalystQaValidator(objectMapper, promptBundle.outputSchemaJson());
    this.dailyCapPort = dailyCapPort;
    this.transport = transport;
    this.fallbackQa = new StubAnalystQa();
    this.clock = clock;
  }

  @Override
  public AnalystQaAnswer answer(AnalystQaInput input) {
    LocalDate todayUtc = LocalDate.now(clock);
    if (!dailyCapPort.tryConsumeQuota(todayUtc, dailyCap)) {
      log.warn("metric=fincore.ai.qa.fallback reason=CAP_REACHED cap={}", dailyCap);
      return fallbackQa.answer(input);
    }

    String userPrompt = PromptLoader.renderUserPrompt(promptBundle, input, objectMapper);
    for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
      try {
        String raw = transport.converse(promptBundle.systemPrompt(), userPrompt);
        return validator.parseAndValidate(raw, promptBundle.version(), modelId);
      } catch (RuntimeException ex) {
        log.warn(
            "Bedrock analyst Q&A attempt {}/{} failed for modelId={}: {}",
            attempt,
            MAX_ATTEMPTS,
            modelId,
            ex.getMessage());
      }
    }

    log.warn("metric=fincore.ai.qa.fallback reason=BEDROCK_ERROR_OR_INVALID_JSON");
    return fallbackQa.answer(input);
  }
}
