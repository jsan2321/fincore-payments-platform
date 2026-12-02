package com.fincore.risk.adapters.out.dynamodb;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.alerts.ExplanationContent;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;
import com.fincore.risk.domain.alerts.IndicatorExplanation;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.IndicatorCode;
import com.fincore.risk.domain.scoring.RiskAssessment;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.scoring.TriggeredIndicator;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/** Converts Risk & Alerts domain entities to/from DynamoDB {@link AttributeValue} maps. */
final class DynamoDbMapper {

  private DynamoDbMapper() {}

  static Map<String, AttributeValue> toProfileItem(BehaviorProfile profile, Instant updatedAt) {
    Map<String, AttributeValue> item = new HashMap<>();
    item.put("accountId", AttributeValue.fromS(profile.accountId()));
    item.put("transferCount", AttributeValue.fromN(Long.toString(profile.transferCount())));
    item.put("amountMean", AttributeValue.fromS(profile.amountMean().toPlainString()));
    item.put("amountM2", AttributeValue.fromS(profile.amountM2().toPlainString()));
    item.put(
        "recentTimestamps",
        AttributeValue.fromL(
            profile.recentTimestamps().stream()
                .map(ts -> AttributeValue.fromS(ts.toString()))
                .toList()));
    item.put(
        "knownDestinations",
        AttributeValue.fromL(
            profile.knownDestinations().stream()
                .map(id -> AttributeValue.fromS(id.toString()))
                .toList()));
    if (profile.lastTransferAt() != null) {
      item.put("lastTransferAt", AttributeValue.fromS(profile.lastTransferAt().toString()));
    }
    item.put("version", AttributeValue.fromN(Long.toString(profile.version())));
    item.put("updatedAt", AttributeValue.fromS(updatedAt.toString()));
    return item;
  }

  static BehaviorProfile fromProfileItem(Map<String, AttributeValue> item) {
    List<Instant> timestamps =
        item.containsKey("recentTimestamps")
            ? item.get("recentTimestamps").l().stream().map(av -> Instant.parse(av.s())).toList()
            : List.of();
    List<UUID> destinations =
        item.containsKey("knownDestinations")
            ? item.get("knownDestinations").l().stream().map(av -> UUID.fromString(av.s())).toList()
            : List.of();
    Instant lastTransferAt =
        item.containsKey("lastTransferAt") ? Instant.parse(item.get("lastTransferAt").s()) : null;
    long version = item.containsKey("version") ? Long.parseLong(item.get("version").n()) : 0L;

    return new BehaviorProfile(
        item.get("accountId").s(),
        Long.parseLong(item.get("transferCount").n()),
        new BigDecimal(item.get("amountMean").s()),
        new BigDecimal(item.get("amountM2").s()),
        timestamps,
        destinations,
        lastTransferAt,
        version);
  }

  static Map<String, AttributeValue> toAssessmentItem(RiskAssessment assessment) {
    Map<String, AttributeValue> item = new HashMap<>();
    item.put("transferId", AttributeValue.fromS(assessment.transferId().toString()));
    item.put("eventId", AttributeValue.fromS(assessment.eventId().toString()));
    item.put("sourceAccountId", AttributeValue.fromS(assessment.sourceAccountId().toString()));
    item.put("score", AttributeValue.fromN(Integer.toString(assessment.score())));
    item.put("level", AttributeValue.fromS(assessment.level().name()));
    item.put(
        "indicators",
        AttributeValue.fromL(
            assessment.indicators().stream().map(DynamoDbMapper::toIndicatorAv).toList()));
    item.put("ruleSetVersion", AttributeValue.fromS(assessment.ruleSetVersion()));
    item.put("assessedAt", AttributeValue.fromS(assessment.assessedAt().toString()));
    item.put(
        "assessedDateUtc",
        AttributeValue.fromS(
            assessment.assessedAt().atZone(ZoneOffset.UTC).toLocalDate().toString()));
    if (assessment.correlationId() != null) {
      item.put("correlationId", AttributeValue.fromS(assessment.correlationId()));
    }
    return item;
  }

  static RiskAssessment fromAssessmentItem(Map<String, AttributeValue> item) {
    List<TriggeredIndicator> indicators =
        item.containsKey("indicators")
            ? item.get("indicators").l().stream().map(DynamoDbMapper::fromIndicatorAv).toList()
            : List.of();
    String corr = item.containsKey("correlationId") ? item.get("correlationId").s() : null;
    return new RiskAssessment(
        UUID.fromString(item.get("transferId").s()),
        UUID.fromString(item.get("eventId").s()),
        UUID.fromString(item.get("sourceAccountId").s()),
        Integer.parseInt(item.get("score").n()),
        RiskLevel.valueOf(item.get("level").s()),
        indicators,
        item.get("ruleSetVersion").s(),
        Instant.parse(item.get("assessedAt").s()),
        corr);
  }

  static Map<String, AttributeValue> toAlertItem(Alert alert) {
    Map<String, AttributeValue> item = new HashMap<>();
    item.put("alertId", AttributeValue.fromS(alert.alertId().toString()));
    item.put("transferId", AttributeValue.fromS(alert.transferId().toString()));
    item.put("sourceAccountId", AttributeValue.fromS(alert.sourceAccountId().toString()));
    item.put("score", AttributeValue.fromN(Integer.toString(alert.score())));
    item.put("level", AttributeValue.fromS(alert.level().name()));
    item.put("status", AttributeValue.fromS(alert.status().name()));
    item.put("version", AttributeValue.fromN(Long.toString(alert.version())));
    item.put("explanation", toExplanationAv(alert.explanation()));
    item.put(
        "statusHistory",
        AttributeValue.fromL(
            alert.statusHistory().stream().map(DynamoDbMapper::toHistoryAv).toList()));
    item.put("createdAt", AttributeValue.fromS(alert.createdAt().toString()));
    item.put(
        "createdDateUtc",
        AttributeValue.fromS(alert.createdAt().atZone(ZoneOffset.UTC).toLocalDate().toString()));
    item.put("updatedAt", AttributeValue.fromS(alert.updatedAt().toString()));
    if (alert.correlationId() != null) {
      item.put("correlationId", AttributeValue.fromS(alert.correlationId()));
    }
    return item;
  }

  static Alert fromAlertItem(Map<String, AttributeValue> item) {
    List<AlertStatusHistoryEntry> history =
        item.containsKey("statusHistory")
            ? item.get("statusHistory").l().stream().map(DynamoDbMapper::fromHistoryAv).toList()
            : List.of();
    String corr = item.containsKey("correlationId") ? item.get("correlationId").s() : null;
    return new Alert(
        UUID.fromString(item.get("alertId").s()),
        UUID.fromString(item.get("transferId").s()),
        UUID.fromString(item.get("sourceAccountId").s()),
        Integer.parseInt(item.get("score").n()),
        RiskLevel.valueOf(item.get("level").s()),
        AlertStatus.valueOf(item.get("status").s()),
        Long.parseLong(item.get("version").n()),
        fromExplanationAv(item.get("explanation")),
        history,
        Instant.parse(item.get("createdAt").s()),
        Instant.parse(item.get("updatedAt").s()),
        corr);
  }

  static AttributeValue toExplanationAv(AlertExplanation exp) {
    Map<String, AttributeValue> map = new HashMap<>();
    map.put("status", AttributeValue.fromS(exp.status().name()));
    map.put("aiGenerated", AttributeValue.fromBool(exp.aiGenerated()));
    if (exp.source() != null) {
      map.put("source", AttributeValue.fromS(exp.source().name()));
    }
    if (exp.promptVersion() != null) {
      map.put("promptVersion", AttributeValue.fromS(exp.promptVersion()));
    }
    if (exp.modelId() != null) {
      map.put("modelId", AttributeValue.fromS(exp.modelId()));
    }
    if (exp.generatedAt() != null) {
      map.put("generatedAt", AttributeValue.fromS(exp.generatedAt().toString()));
    }
    if (exp.content() != null) {
      map.put("content", toContentAv(exp.content()));
    }
    return AttributeValue.fromM(map);
  }

  static AttributeValue toHistoryAv(AlertStatusHistoryEntry entry) {
    Map<String, AttributeValue> map = new HashMap<>();
    map.put("from", AttributeValue.fromS(entry.from().name()));
    map.put("to", AttributeValue.fromS(entry.to().name()));
    map.put("actor", AttributeValue.fromS(entry.actor()));
    map.put("note", AttributeValue.fromS(entry.note() == null ? "" : entry.note()));
    map.put("at", AttributeValue.fromS(entry.at().toString()));
    return AttributeValue.fromM(map);
  }

  private static AttributeValue toIndicatorAv(TriggeredIndicator ind) {
    return AttributeValue.fromM(
        Map.of(
            "code", AttributeValue.fromS(ind.code().name()),
            "points", AttributeValue.fromN(Integer.toString(ind.points())),
            "detail", AttributeValue.fromS(ind.detail())));
  }

  private static TriggeredIndicator fromIndicatorAv(AttributeValue av) {
    Map<String, AttributeValue> map = av.m();
    return new TriggeredIndicator(
        IndicatorCode.valueOf(map.get("code").s()),
        Integer.parseInt(map.get("points").n()),
        map.get("detail").s());
  }

  private static AlertStatusHistoryEntry fromHistoryAv(AttributeValue av) {
    Map<String, AttributeValue> map = av.m();
    return new AlertStatusHistoryEntry(
        AlertStatus.valueOf(map.get("from").s()),
        AlertStatus.valueOf(map.get("to").s()),
        map.get("actor").s(),
        map.containsKey("note") ? map.get("note").s() : "",
        Instant.parse(map.get("at").s()));
  }

  private static AlertExplanation fromExplanationAv(AttributeValue av) {
    if (av == null || av.m() == null || av.m().isEmpty()) {
      return AlertExplanation.pending();
    }
    Map<String, AttributeValue> map = av.m();
    ExplanationStatus status = ExplanationStatus.valueOf(map.get("status").s());
    ExplanationSource source =
        map.containsKey("source") ? ExplanationSource.valueOf(map.get("source").s()) : null;
    boolean aiGenerated =
        map.containsKey("aiGenerated") && Boolean.TRUE.equals(map.get("aiGenerated").bool());
    String promptVersion = map.containsKey("promptVersion") ? map.get("promptVersion").s() : null;
    String modelId = map.containsKey("modelId") ? map.get("modelId").s() : null;
    Instant generatedAt =
        map.containsKey("generatedAt") ? Instant.parse(map.get("generatedAt").s()) : null;
    ExplanationContent content =
        map.containsKey("content") ? fromContentAv(map.get("content")) : null;
    return new AlertExplanation(
        status, source, aiGenerated, promptVersion, modelId, generatedAt, content);
  }

  private static AttributeValue toContentAv(ExplanationContent content) {
    List<AttributeValue> inds =
        content.indicatorExplanations().stream()
            .map(
                ie ->
                    AttributeValue.fromM(
                        Map.of(
                            "indicator", AttributeValue.fromS(ie.indicator()),
                            "explanation", AttributeValue.fromS(ie.explanation()))))
            .toList();
    List<AttributeValue> steps =
        content.suggestedReviewSteps().stream().map(AttributeValue::fromS).toList();
    return AttributeValue.fromM(
        Map.of(
            "summary", AttributeValue.fromS(content.summary()),
            "indicatorExplanations", AttributeValue.fromL(inds),
            "suggestedReviewSteps", AttributeValue.fromL(steps),
            "disclaimer", AttributeValue.fromS(content.disclaimer())));
  }

  private static ExplanationContent fromContentAv(AttributeValue av) {
    Map<String, AttributeValue> map = av.m();
    List<IndicatorExplanation> inds =
        map.get("indicatorExplanations").l().stream()
            .map(
                item ->
                    new IndicatorExplanation(
                        item.m().get("indicator").s(), item.m().get("explanation").s()))
            .toList();
    List<String> steps =
        map.get("suggestedReviewSteps").l().stream().map(AttributeValue::s).toList();
    return new ExplanationContent(map.get("summary").s(), inds, steps, map.get("disclaimer").s());
  }
}
