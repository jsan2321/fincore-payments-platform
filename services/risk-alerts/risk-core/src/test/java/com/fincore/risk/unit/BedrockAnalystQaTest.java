package com.fincore.risk.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.adapters.out.bedrock.BedrockAnalystQa;
import com.fincore.risk.adapters.out.bedrock.ConverseTransport;
import com.fincore.risk.adapters.out.bedrock.PromptBundle;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.adapters.out.bedrock.StubAnalystQa;
import com.fincore.risk.application.AskAlertQuestionUseCase;
import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.ai.AnalystQaInput;
import com.fincore.risk.domain.ai.IndicatorSummary;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.ports.DailyCapPort;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import com.fincore.risk.domain.shared.DomainException;
import com.fincore.risk.domain.shared.ErrorCode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Tests Bedrock analyst Q&amp;A validation, retry, daily cap, fallback, and data minimization. */
@Tag("TS-11")
class BedrockAnalystQaTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final PromptBundle BUNDLE = PromptLoader.load(PromptLoader.DEFAULT_QA_VERSION);
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-01T15:00:00Z"), ZoneOffset.UTC);

  private static AnalystQaInput sampleInput() {
    return new AnalystQaInput(
        "v1",
        85,
        RiskLevel.HIGH,
        AlertStatus.OPEN,
        List.of(
            new IndicatorSummary("UNUSUAL_AMOUNT", 40, "Transfer exceeds historical baseline"),
            new IndicatorSummary(
                "LARGE_AMOUNT", 20, "Amount meets or exceeds large-transfer threshold")),
        "5_TO_20",
        2,
        3,
        "Flagged for review due to unusual transfer behavior.",
        "Why did UNUSUAL_AMOUNT trigger?");
  }

  private static String validQaJson() {
    return """
        {
          "answer": "UNUSUAL_AMOUNT triggered because the transfer exceeded the account's historical Welford baseline under rule set v1.",
          "citedSignals": ["UNUSUAL_AMOUNT", "LARGE_AMOUNT"],
          "suggestedFollowUps": ["Verify recent transfer history with the customer."],
          "disclaimer": "AI-generated analyst Q&A summary for human review only; not a fraud determination."
        }
        """;
  }

  @Test
  void validBedrockResponseReturnsBedrockSource() {
    BedrockAnalystQa qa =
        new BedrockAnalystQa(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            (sys, usr) -> validQaJson(),
            FIXED_CLOCK);

    AnalystQaAnswer answer = qa.answer(sampleInput());
    assertThat(answer.source()).isEqualTo(ExplanationSource.BEDROCK);
    assertThat(answer.promptVersion()).isEqualTo("alert-qa/v2");
    assertThat(answer.modelId()).isEqualTo("amazon.nova-micro-v1:0");
    assertThat(answer.citedSignals()).containsExactly("UNUSUAL_AMOUNT", "LARGE_AMOUNT");
  }

  @Test
  void proseWrappedAndFencedQaJsonFromBedrockIsExtractedCleanly() {
    BedrockAnalystQa qa =
        new BedrockAnalystQa(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            (sys, usr) -> "Here is the answer:\n```json\n" + validQaJson() + "\n```\nEnd.",
            FIXED_CLOCK);

    AnalystQaAnswer answer = qa.answer(sampleInput());
    assertThat(answer.source()).isEqualTo(ExplanationSource.BEDROCK);
    assertThat(answer.promptVersion()).isEqualTo("alert-qa/v2");
  }

  @Test
  void forbiddenPhraseTriggersRetryThenFallsBackToTemplate() {
    AtomicInteger calls = new AtomicInteger();
    ConverseTransport decisive =
        (sys, usr) -> {
          calls.incrementAndGet();
          return """
              {
                "answer": "This transaction is confirmed fraud and you should block the account.",
                "citedSignals": ["UNUSUAL_AMOUNT"],
                "suggestedFollowUps": ["Review history."],
                "disclaimer": "Advisory only."
              }
              """;
        };
    BedrockAnalystQa qa =
        new BedrockAnalystQa(
            "amazon.nova-micro-v1:0",
            50,
            BUNDLE,
            MAPPER,
            (date, cap) -> true,
            decisive,
            FIXED_CLOCK);

    AnalystQaAnswer answer = qa.answer(sampleInput());
    assertThat(calls.get()).isEqualTo(2);
    assertThat(answer.source()).isEqualTo(ExplanationSource.TEMPLATE);
    assertThat(answer.modelId()).isNull();
  }

  @Test
  void retrySucceedsAfterFirstTimeout() {
    AtomicInteger calls = new AtomicInteger();
    ConverseTransport flaky =
        (sys, usr) -> {
          if (calls.incrementAndGet() == 1) {
            throw new RuntimeException("Simulated timeout");
          }
          return validQaJson();
        };
    BedrockAnalystQa qa =
        new BedrockAnalystQa(
            "amazon.nova-micro-v1:0", 50, BUNDLE, MAPPER, (date, cap) -> true, flaky, FIXED_CLOCK);

    AnalystQaAnswer answer = qa.answer(sampleInput());
    assertThat(calls.get()).isEqualTo(2);
    assertThat(answer.source()).isEqualTo(ExplanationSource.BEDROCK);
  }

  @Test
  void dailyCapReachedFallsBackWithoutCallingBedrock() {
    AtomicInteger capCounter = new AtomicInteger();
    AtomicInteger bedrockCalls = new AtomicInteger();
    DailyCapPort capPort = (date, cap) -> capCounter.incrementAndGet() <= cap;
    BedrockAnalystQa qa =
        new BedrockAnalystQa(
            "amazon.nova-micro-v1:0",
            2,
            BUNDLE,
            MAPPER,
            capPort,
            (sys, usr) -> {
              bedrockCalls.incrementAndGet();
              return validQaJson();
            },
            FIXED_CLOCK);

    assertThat(qa.answer(sampleInput()).source()).isEqualTo(ExplanationSource.BEDROCK);
    assertThat(qa.answer(sampleInput()).source()).isEqualTo(ExplanationSource.BEDROCK);
    AnalystQaAnswer third = qa.answer(sampleInput());
    assertThat(third.source()).isEqualTo(ExplanationSource.TEMPLATE);
    assertThat(bedrockCalls.get()).isEqualTo(2);
  }

  @Test
  @Tag("TS-12")
  void qaPromptNeverContainsIdsExactAmountsOrTimestamps() throws Exception {
    UUID alertId = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    UUID transferId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    UUID sourceId = UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");
    UUID destId = UUID.fromString("dddddddd-dddd-4ddd-8ddd-dddddddddddd");
    Instant exactTimestamp = Instant.parse("2026-12-01T07:15:33Z");

    RiskAssessment assessment =
        new RiskAssessment(
            transferId,
            UUID.randomUUID(),
            sourceId,
            85,
            RiskLevel.HIGH,
            List.of(
                new TriggeredIndicator(
                    IndicatorCode.UNUSUAL_AMOUNT, 40, "Transfer exceeds historical baseline")),
            "v1",
            exactTimestamp,
            "corr-canary");
    Alert alert =
        new Alert(
            alertId,
            transferId,
            sourceId,
            85,
            RiskLevel.HIGH,
            AlertStatus.OPEN,
            1L,
            AlertExplanation.pending(),
            List.of(),
            exactTimestamp,
            exactTimestamp,
            "corr-canary");
    BehaviorProfile profile =
        new BehaviorProfile(
            sourceId.toString(),
            8L,
            new BigDecimal("123.45"),
            new BigDecimal("456.78"),
            List.of(exactTimestamp),
            List.of(destId),
            exactTimestamp,
            8L);

    AnalystQaInput input =
        AnalystQaInput.from(
            alert, Optional.of(assessment), Optional.of(profile), "Why was this flagged?");
    String rendered = PromptLoader.renderUserPrompt(BUNDLE, input, MAPPER);

    assertThat(rendered)
        .doesNotContain(alertId.toString())
        .doesNotContain(transferId.toString())
        .doesNotContain(sourceId.toString())
        .doesNotContain(destId.toString())
        .doesNotContain("123.45")
        .doesNotContain("456.78")
        .doesNotContain("07:15:33")
        .doesNotContain("corr-canary");
  }

  @Test
  void useCaseValidatesQuestionAndMissingAlert() {
    AlertRepository emptyAlerts =
        new AlertRepository() {
          @Override
          public Optional<Alert> findById(UUID alertId) {
            return Optional.empty();
          }

          @Override
          public AlertPage listByStatus(
              AlertStatus status, Optional<RiskLevel> levelFilter, String cursor, int limit) {
            return new AlertPage(List.of(), null);
          }

          @Override
          public void attachExplanation(
              UUID alertId, AlertExplanation explanation, Instant updatedAt) {}

          @Override
          public Alert transitionStatus(
              UUID alertId,
              AlertStatus expectedCurrentStatus,
              AlertStatus newStatus,
              long expectedVersion,
              AlertStatusHistoryEntry historyEntry) {
            throw new UnsupportedOperationException();
          }

          @Override
          public List<Alert> findByDate(LocalDate dateUtc) {
            return List.of();
          }
        };

    AssessmentRepository emptyAssessments =
        new AssessmentRepository() {
          @Override
          public Optional<RiskAssessment> findByTransferId(UUID transferId) {
            return Optional.empty();
          }

          @Override
          public List<RiskAssessment> findByDate(LocalDate dateUtc) {
            return List.of();
          }
        };

    AskAlertQuestionUseCase useCase =
        new AskAlertQuestionUseCase(
            emptyAlerts, emptyAssessments, acc -> Optional.empty(), new StubAnalystQa());

    UUID id = UUID.randomUUID();
    assertThatThrownBy(() -> useCase.ask(id, "   "))
        .isInstanceOf(DomainException.class)
        .extracting(ex -> ((DomainException) ex).errorCode())
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    assertThatThrownBy(() -> useCase.ask(id, "x".repeat(501)))
        .isInstanceOf(DomainException.class)
        .extracting(ex -> ((DomainException) ex).errorCode())
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    assertThatThrownBy(() -> useCase.ask(id, "Why was this flagged?"))
        .isInstanceOf(DomainException.class)
        .extracting(ex -> ((DomainException) ex).errorCode())
        .isEqualTo(ErrorCode.ALERT_NOT_FOUND);
  }
}
