package com.fincore.risk.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.adapters.out.bedrock.BedrockExplainer;
import com.fincore.risk.adapters.out.bedrock.ConverseTransport;
import com.fincore.risk.adapters.out.bedrock.PromptBundle;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.application.ScoreTransferUseCase;
import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.DailyCapPort;
import com.fincore.risk.domain.ports.RiskProfileRepository;
import com.fincore.risk.domain.ports.RiskTransactionPort;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TransferSignal;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Tests Bedrock JSON validation, single retry, daily cap, and template fallback. */
@Tag("TS-11")
class BedrockExplainerTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final PromptBundle BUNDLE = PromptLoader.load(PromptLoader.DEFAULT_VERSION);
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-01T15:00:00Z"), ZoneOffset.UTC);

  private static AiExplanationInput sampleInput() {
    return new AiExplanationInput(
        "v1",
        85,
        RiskLevel.HIGH,
        List.of("LARGE_AMOUNT", "NEW_BENEFICIARY"),
        null,
        "10K_PLUS",
        1,
        "AFTERNOON_12_18",
        "COLD_START_LT_5");
  }

  private static String validResponseJson() {
    return """
        {
          "summary": "Transfer flagged for review with HIGH score 85 under rule set v1.",
          "indicatorExplanations": [
            {"indicator": "LARGE_AMOUNT", "explanation": "Transfer falls in 10K_PLUS bucket."},
            {"indicator": "NEW_BENEFICIARY", "explanation": "First transfer to destination."}
          ],
          "suggestedReviewSteps": ["Verify destination with customer."],
          "disclaimer": "AI-generated summary for human review only; not a fraud determination."
        }
        """;
  }

  @Test
  void validBedrockResponseReturnsBedrockSource() {
    BedrockExplainer explainer =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            (sys, usr) -> validResponseJson(),
            FIXED_CLOCK);

    ExplanationResult result = explainer.explain(sampleInput());
    assertThat(result.source()).isEqualTo(ExplanationSource.BEDROCK);
    assertThat(result.status()).isEqualTo(ExplanationStatus.READY);
    assertThat(result.promptVersion()).isEqualTo("alert-explanation/v2");
    assertThat(result.modelId()).isEqualTo("amazon.nova-micro-v1:0");
  }

  @Test
  void proseWrappedAndFencedJsonFromBedrockIsExtractedCleanly() {
    BedrockExplainer explainer =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            (sys, usr) ->
                "Here is the JSON explanation:\n```json\n" + validResponseJson() + "\n```",
            FIXED_CLOCK);

    ExplanationResult result = explainer.explain(sampleInput());
    assertThat(result.source()).isEqualTo(ExplanationSource.BEDROCK);
    assertThat(result.status()).isEqualTo(ExplanationStatus.READY);
  }

  @Test
  void invalidJsonRetriesOnceThenFallsBackToTemplateOnSecondFailure() {
    AtomicInteger calls = new AtomicInteger();
    ConverseTransport alwaysInvalid =
        (sys, usr) -> {
          calls.incrementAndGet();
          return "{not-valid-json";
        };
    BedrockExplainer explainer =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            alwaysInvalid,
            FIXED_CLOCK);

    ExplanationResult result = explainer.explain(sampleInput());
    assertThat(calls.get()).isEqualTo(2);
    assertThat(result.source()).isEqualTo(ExplanationSource.TEMPLATE);
    assertThat(result.status()).isEqualTo(ExplanationStatus.FALLBACK);
  }

  @Test
  void retrySucceedsOnSecondAttemptWhenFirstThrowsTimeout() {
    AtomicInteger calls = new AtomicInteger();
    ConverseTransport flaky =
        (sys, usr) -> {
          if (calls.incrementAndGet() == 1) {
            throw new RuntimeException("Simulated timeout");
          }
          return validResponseJson();
        };
    BedrockExplainer explainer =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0", 50, BUNDLE, MAPPER, (date, cap) -> true, flaky, FIXED_CLOCK);

    ExplanationResult result = explainer.explain(sampleInput());
    assertThat(calls.get()).isEqualTo(2);
    assertThat(result.source()).isEqualTo(ExplanationSource.BEDROCK);
  }

  @Test
  void fiftyFirstCallReachesDailyCapAndFallsBackWithoutCallingBedrock() {
    AtomicInteger capCounter = new AtomicInteger();
    AtomicInteger bedrockCalls = new AtomicInteger();
    DailyCapPort capPort = (date, cap) -> capCounter.incrementAndGet() <= cap;
    BedrockExplainer explainer =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            capPort,
            (sys, usr) -> {
              bedrockCalls.incrementAndGet();
              return validResponseJson();
            },
            FIXED_CLOCK);

    AiExplanationInput input = sampleInput();
    for (int i = 0; i < 50; i++) {
      assertThat(explainer.explain(input).source()).isEqualTo(ExplanationSource.BEDROCK);
    }
    ExplanationResult fiftyFirst = explainer.explain(input);
    assertThat(fiftyFirst.source()).isEqualTo(ExplanationSource.TEMPLATE);
    assertThat(fiftyFirst.status()).isEqualTo(ExplanationStatus.FALLBACK);
    assertThat(bedrockCalls.get()).isEqualTo(50);
  }

  @Test
  void alertIsStillPersistedWhenBedrockFailsInScoreUseCase() {
    AtomicReference<Alert> savedAlert = new AtomicReference<>();
    AtomicReference<AlertExplanation> attachedExplanation = new AtomicReference<>();

    BedrockExplainer failingBedrock =
        new BedrockExplainer(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            (sys, usr) -> {
              throw new RuntimeException("Bedrock down");
            },
            FIXED_CLOCK);

    RiskScoringEngine engine =
        new RiskScoringEngine(
            new RiskConfig(
                "v1", 40, 20, 25, 15, 10, new BigDecimal("10000.00"), 5, 5, 10, 0, 4, 40, 70, 35),
            FIXED_CLOCK);

    RiskProfileRepository profileRepo = id -> Optional.empty();
    RiskTransactionPort txPort =
        new RiskTransactionPort() {
          @Override
          public boolean commitAssessment(
              UUID eventId,
              Instant processedAt,
              long priorVersion,
              BehaviorProfile updated,
              RiskAssessment assessment,
              Optional<Alert> alert) {
            alert.ifPresent(savedAlert::set);
            return true;
          }

          @Override
          public boolean markDepositProcessed(UUID eventId, Instant processedAt) {
            return true;
          }
        };
    AlertRepository alertRepo =
        new AlertRepository() {
          @Override
          public Optional<Alert> findById(UUID alertId) {
            return Optional.empty();
          }

          @Override
          public AlertPage listByStatus(
              AlertStatus s, Optional<RiskLevel> lvl, String cursor, int limit) {
            return new AlertPage(List.of(), null);
          }

          @Override
          public void attachExplanation(UUID alertId, AlertExplanation explanation, Instant at) {
            attachedExplanation.set(explanation);
          }

          @Override
          public Alert transitionStatus(
              UUID id,
              AlertStatus expected,
              AlertStatus next,
              long ver,
              AlertStatusHistoryEntry entry) {
            throw new UnsupportedOperationException();
          }

          @Override
          public List<Alert> findByDate(LocalDate dateUtc) {
            return List.of();
          }
        };

    ScoreTransferUseCase useCase =
        new ScoreTransferUseCase(
            engine, profileRepo, owner -> Set.of(), txPort, alertRepo, failingBedrock, FIXED_CLOCK);

    useCase.score(
        new TransferSignal(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "TRANSFER",
            UUID.randomUUID(),
            "owner-1",
            UUID.randomUUID(),
            new BigDecimal("12000.00"),
            "PEN",
            Instant.parse("2026-12-01T15:00:00Z"),
            "corr-1"));

    assertThat(savedAlert.get()).isNotNull();
    assertThat(savedAlert.get().status()).isEqualTo(AlertStatus.OPEN);
    assertThat(attachedExplanation.get()).isNotNull();
    assertThat(attachedExplanation.get().source()).isEqualTo(ExplanationSource.TEMPLATE);
    assertThat(attachedExplanation.get().status()).isEqualTo(ExplanationStatus.FALLBACK);
  }
}
