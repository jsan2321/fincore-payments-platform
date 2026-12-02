package com.fincore.risk.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.adapters.out.bedrock.PromptBundle;
import com.fincore.risk.adapters.out.bedrock.PromptLoader;
import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.rules.OddHoursRule;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Verifies AI prompt payload contains zero IDs, names, exact amounts, or timestamps. */
@Tag("TS-12")
class DataMinimizationTest {

  @Test
  void promptInputExcludesSensitiveAndIdentifyingFields() throws Exception {
    UUID eventId = UUID.fromString("aaaaaaaa-1111-4111-8111-111111111111");
    UUID transferId = UUID.fromString("bbbbbbbb-2222-4222-8222-222222222222");
    UUID sourceAccountId = UUID.fromString("cccccccc-3333-4333-8333-333333333333");
    UUID destAccountId = UUID.fromString("dddddddd-4444-4444-8444-444444444444");
    String canaryOwner = "JaneDoe-Owner-Canary";
    String exactAmount = "12345.67";
    String exactCompletedAt = "2026-12-01T07:13:49.123Z";
    String canaryCorr = "corr-canary-FC0000000042-RentPayment";

    TransferSignal signal =
        new TransferSignal(
            eventId,
            transferId,
            "TRANSFER",
            sourceAccountId,
            canaryOwner,
            destAccountId,
            new BigDecimal(exactAmount),
            "PEN",
            Instant.parse(exactCompletedAt),
            canaryCorr);

    BehaviorProfile prior =
        new BehaviorProfile(
            sourceAccountId.toString(),
            6L,
            new BigDecimal("1000.00"),
            new BigDecimal("50000.00"),
            List.of(),
            List.of(),
            Instant.parse("2026-11-30T10:00:00Z"),
            6L);

    RiskScoringEngine engine =
        new RiskScoringEngine(
            RiskConfig.defaults(),
            Clock.fixed(Instant.parse("2026-12-01T07:14:00Z"), ZoneOffset.UTC));
    RiskAssessment assessment = engine.evaluate(signal, prior, Set.of());

    AiExplanationInput input =
        AiExplanationInput.from(
            signal, prior, assessment, RiskConfig.defaults(), OddHoursRule.LIMA_ZONE);

    PromptBundle bundle = PromptLoader.load(PromptLoader.DEFAULT_VERSION);
    ObjectMapper mapper = new ObjectMapper();
    String rendered = PromptLoader.renderUserPrompt(bundle, input, mapper);
    String fullPayload = bundle.systemPrompt() + "\n" + rendered;

    assertThat(fullPayload)
        .doesNotContain(eventId.toString())
        .doesNotContain(transferId.toString())
        .doesNotContain(sourceAccountId.toString())
        .doesNotContain(destAccountId.toString())
        .doesNotContain(canaryOwner)
        .doesNotContain(exactAmount)
        .doesNotContain(exactCompletedAt)
        .doesNotContain("FC0000000042")
        .doesNotContain("RentPayment")
        .doesNotContain(canaryCorr);

    assertThat(input.amountToMeanRatio()).isEqualTo(12.3);
    assertThat(input.amountBucket()).isEqualTo("10K_PLUS");
    assertThat(input.timeOfDayBucket()).isEqualTo("LATE_NIGHT_00_05");
  }
}
