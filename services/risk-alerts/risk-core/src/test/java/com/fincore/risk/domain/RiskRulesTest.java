package com.fincore.risk.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.fincore.risk.domain.rules.HighFrequencyRule;
import com.fincore.risk.domain.rules.LargeAmountRule;
import com.fincore.risk.domain.rules.NewBeneficiaryRule;
import com.fincore.risk.domain.rules.OddHoursRule;
import com.fincore.risk.domain.rules.RiskRule;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.rules.UnusualAmountRule;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** Table-driven deterministic rule tests targeting 100% rule coverage. */
@Tag("TS-10")
class RiskRulesTest {

  private static final UUID SRC = UUID.fromString("10000001-0000-4000-8000-000000000001");
  private static final UUID KNOWN_DEST = UUID.fromString("10000002-0000-4000-8000-000000000002");
  private static final UUID NEW_DEST = UUID.fromString("10000003-0000-4000-8000-000000000003");
  private static final RiskConfig DEFAULT_CONFIG = RiskConfig.defaults();
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-01T15:00:00Z"), ZoneOffset.UTC);

  @ParameterizedTest(name = "UNUSUAL_AMOUNT count={0}, mean={1}, m2={2}, amt={3} -> {4}")
  @MethodSource("unusualAmountCases")
  void unusualAmountRuleBoundaries(
      long count, String mean, String m2, String amount, boolean expectedTriggered) {
    UnusualAmountRule rule = new UnusualAmountRule();
    assertThat(rule.indicatorCode()).isEqualTo(IndicatorCode.UNUSUAL_AMOUNT);

    BehaviorProfile profile =
        new BehaviorProfile(
            SRC.toString(),
            count,
            new BigDecimal(mean),
            new BigDecimal(m2),
            List.of(),
            List.of(KNOWN_DEST),
            Instant.parse("2026-12-01T12:00:00Z"),
            count);
    TransferSignal signal = signal(KNOWN_DEST, amount, "2026-12-01T15:00:00Z");

    var result = rule.evaluate(signal, profile, Set.of(), DEFAULT_CONFIG);
    assertThat(result.isPresent()).isEqualTo(expectedTriggered);
    result.ifPresent(ind -> assertThat(ind.points()).isEqualTo(40));
  }

  static Stream<Arguments> unusualAmountCases() {
    // n=5, mean=100, m2=0 -> stddev=0 -> threshold=max(100, 300)=300
    // n=5, mean=100, m2=40000 -> variance=10000 -> stddev=100 -> threshold=max(400, 300)=400
    return Stream.of(
        Arguments.of(4L, "100.00", "0.00", "5000.00", false),
        Arguments.of(5L, "100.00", "0.00", "300.00", false),
        Arguments.of(5L, "100.00", "0.00", "300.01", true),
        Arguments.of(5L, "100.00", "40000.00", "400.00", false),
        Arguments.of(5L, "100.00", "40000.00", "400.01", true));
  }

  @ParameterizedTest(name = "LARGE_AMOUNT amt={0} -> {1}")
  @CsvSource({"9999.99,false", "10000.00,true", "25000.00,true"})
  void largeAmountRuleBoundaries(String amount, boolean expectedTriggered) {
    LargeAmountRule rule = new LargeAmountRule();
    assertThat(rule.indicatorCode()).isEqualTo(IndicatorCode.LARGE_AMOUNT);

    var result =
        rule.evaluate(
            signal(KNOWN_DEST, amount, "2026-12-01T15:00:00Z"),
            BehaviorProfile.empty(SRC.toString()),
            Set.of(),
            DEFAULT_CONFIG);
    assertThat(result.isPresent()).isEqualTo(expectedTriggered);
    result.ifPresent(ind -> assertThat(ind.points()).isEqualTo(20));
  }

  @ParameterizedTest(name = "HIGH_FREQUENCY timestamps={0} -> {1}")
  @MethodSource("highFrequencyCases")
  void highFrequencyRuleBoundaries(List<Instant> recent, boolean expectedTriggered) {
    HighFrequencyRule rule = new HighFrequencyRule();
    assertThat(rule.indicatorCode()).isEqualTo(IndicatorCode.HIGH_FREQUENCY);

    Instant now = Instant.parse("2026-12-01T15:00:00Z");
    BehaviorProfile profile =
        new BehaviorProfile(
            SRC.toString(),
            recent.size(),
            BigDecimal.TEN,
            BigDecimal.ZERO,
            recent,
            List.of(KNOWN_DEST),
            now.minusSeconds(30),
            recent.size());

    var result =
        rule.evaluate(
            signal(KNOWN_DEST, "50.00", now.toString()), profile, Set.of(), DEFAULT_CONFIG);
    assertThat(result.isPresent()).isEqualTo(expectedTriggered);
    result.ifPresent(ind -> assertThat(ind.points()).isEqualTo(25));
  }

  static Stream<Arguments> highFrequencyCases() {
    Instant now = Instant.parse("2026-12-01T15:00:00Z");
    Instant exactStart = now.minus(10, ChronoUnit.MINUTES);
    Instant outsideBefore = exactStart.minusSeconds(1);
    Instant outsideAfter = now.plusSeconds(1);

    return Stream.of(
        Arguments.of(
            List.of(now.minusSeconds(300), now.minusSeconds(200), now.minusSeconds(100)), false),
        Arguments.of(
            List.of(
                outsideBefore, now.minusSeconds(300), now.minusSeconds(200), now.minusSeconds(100)),
            false),
        Arguments.of(
            List.of(
                outsideAfter, now.minusSeconds(300), now.minusSeconds(200), now.minusSeconds(100)),
            false),
        Arguments.of(
            List.of(
                exactStart, now.minusSeconds(300), now.minusSeconds(200), now.minusSeconds(100)),
            true));
  }

  @ParameterizedTest(name = "NEW_BENEFICIARY dest={0}, trusted={1} -> {2}")
  @MethodSource("newBeneficiaryCases")
  void newBeneficiaryRuleBoundaries(
      UUID dest, Set<UUID> trustedDestinations, boolean expectedTriggered) {
    NewBeneficiaryRule rule = new NewBeneficiaryRule();
    assertThat(rule.indicatorCode()).isEqualTo(IndicatorCode.NEW_BENEFICIARY);

    BehaviorProfile profile =
        new BehaviorProfile(
            SRC.toString(),
            1L,
            BigDecimal.TEN,
            BigDecimal.ZERO,
            List.of(),
            List.of(KNOWN_DEST),
            Instant.parse("2026-12-01T14:00:00Z"),
            1L);
    var result =
        rule.evaluate(
            signal(dest, "50.00", "2026-12-01T15:00:00Z"),
            profile,
            trustedDestinations,
            DEFAULT_CONFIG);
    assertThat(result.isPresent()).isEqualTo(expectedTriggered);
    result.ifPresent(ind -> assertThat(ind.points()).isEqualTo(15));
  }

  static Stream<Arguments> newBeneficiaryCases() {
    return Stream.of(
        Arguments.of(NEW_DEST, Set.of(), true),
        Arguments.of(NEW_DEST, null, true),
        Arguments.of(KNOWN_DEST, Set.of(), false),
        Arguments.of(NEW_DEST, Set.of(NEW_DEST), false));
  }

  @ParameterizedTest(name = "ODD_HOURS utc={0} -> {1}")
  @CsvSource({
    "2026-12-01T04:59:59Z,false", // 23:59:59 Lima
    "2026-12-01T05:00:00Z,true", // 00:00:00 Lima
    "2026-12-01T09:59:59Z,true", // 04:59:59 Lima
    "2026-12-01T10:00:00Z,false" // 05:00:00 Lima
  })
  void oddHoursRuleAmericaLimaBoundaries(String utcIso, boolean expectedTriggered) {
    OddHoursRule rule = new OddHoursRule();
    assertThat(rule.indicatorCode()).isEqualTo(IndicatorCode.ODD_HOURS);

    var result =
        rule.evaluate(
            signal(KNOWN_DEST, "50.00", utcIso),
            BehaviorProfile.empty(SRC.toString()),
            Set.of(),
            DEFAULT_CONFIG);
    assertThat(result.isPresent()).isEqualTo(expectedTriggered);
    result.ifPresent(ind -> assertThat(ind.points()).isEqualTo(10));
  }

  @Test
  void oddHoursCustomStartHourFloorRespected() {
    RiskConfig custom =
        new RiskConfig(
            "v2", 40, 20, 25, 15, 10, new BigDecimal("10000.00"), 5, 5, 10, 1, 4, 40, 70, 70);
    OddHoursRule rule = new OddHoursRule();
    // 05:30Z is 00:30 Lima -> below custom start=1
    assertThat(
            rule.evaluate(
                signal(KNOWN_DEST, "50.00", "2026-12-01T05:30:00Z"),
                BehaviorProfile.empty(SRC.toString()),
                Set.of(),
                custom))
        .isEmpty();
  }

  @ParameterizedTest(name = "RiskLevel boundary score={0} -> {1}")
  @CsvSource({"0,LOW", "39,LOW", "40,MEDIUM", "69,MEDIUM", "70,HIGH", "100,HIGH"})
  void levelClassificationBoundaries(int score, RiskLevel expectedLevel) {
    RiskRule synthetic =
        new RiskRule() {
          @Override
          public IndicatorCode indicatorCode() {
            return IndicatorCode.LARGE_AMOUNT;
          }

          @Override
          public java.util.Optional<TriggeredIndicator> evaluate(
              TransferSignal t, BehaviorProfile p, Set<UUID> td, RiskConfig c) {
            return java.util.Optional.of(
                new TriggeredIndicator(IndicatorCode.LARGE_AMOUNT, score, "test"));
          }
        };
    RiskScoringEngine engine =
        new RiskScoringEngine(List.of(synthetic), DEFAULT_CONFIG, FIXED_CLOCK);
    RiskAssessment assessment =
        engine.evaluate(
            signal(KNOWN_DEST, "10.00", "2026-12-01T15:00:00Z"),
            BehaviorProfile.empty(SRC.toString()),
            Set.of());
    assertThat(assessment.score()).isEqualTo(score);
    assertThat(assessment.level()).isEqualTo(expectedLevel);
  }

  @Test
  void engineCapsAt100ScoresBeforeProfileUpdateAndIsDeterministic100Times() {
    RiskScoringEngine engine = new RiskScoringEngine(DEFAULT_CONFIG, FIXED_CLOCK);
    assertThat(engine.config()).isEqualTo(DEFAULT_CONFIG);
    Instant txTime = Instant.parse("2026-12-01T07:15:00Z"); // 02:15 Lima (ODD_HOURS)
    BehaviorProfile profile =
        new BehaviorProfile(
            SRC.toString(),
            10L,
            new BigDecimal("300.00"),
            new BigDecimal("22500.00"), // stddev = 50
            List.of(
                txTime.minusSeconds(240),
                txTime.minusSeconds(180),
                txTime.minusSeconds(120),
                txTime.minusSeconds(60)),
            List.of(KNOWN_DEST),
            txTime.minusSeconds(60),
            10L);

    TransferSignal signal = signal(NEW_DEST, "12000.00", txTime.toString());

    RiskAssessment baseline = engine.evaluate(signal, profile, Set.of());
    assertThat(baseline.score()).isEqualTo(100); // 40+20+25+15+10=110 capped at 100
    assertThat(baseline.level()).isEqualTo(RiskLevel.HIGH);
    assertThat(baseline.ruleSetVersion()).isEqualTo("v1");
    assertThat(baseline.indicators()).hasSize(5);

    for (int i = 0; i < 100; i++) {
      assertThat(engine.evaluate(signal, profile, Set.of())).isEqualTo(baseline);
    }

    // Score-before-update guarantee: cold start first huge transfer must NOT trigger
    // UNUSUAL_AMOUNT by polluting its own prior mean.
    BehaviorProfile coldProfile = BehaviorProfile.empty(SRC.toString());
    RiskAssessment cold =
        engine.evaluate(
            signal(KNOWN_DEST, "15000.00", "2026-12-01T15:00:00Z"), coldProfile, Set.of());
    assertThat(cold.indicators())
        .extracting(TriggeredIndicator::code)
        .doesNotContain(IndicatorCode.UNUSUAL_AMOUNT);
  }

  private static TransferSignal signal(UUID dest, String amount, String completedAtIso) {
    return new TransferSignal(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "TRANSFER",
        SRC,
        "owner-1",
        dest,
        new BigDecimal(amount),
        "PEN",
        Instant.parse(completedAtIso),
        "corr-test");
  }
}
