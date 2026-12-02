package com.fincore.risk.adapters.out.dynamodb;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.alerts.AlertExplanation;
import com.fincore.risk.domain.alerts.AlertPage;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.AlertStatusHistoryEntry;
import com.fincore.risk.domain.ports.AlertRepository;
import com.fincore.risk.domain.scoring.RiskLevel;
import com.fincore.risk.domain.shared.DomainException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;

/** DynamoDB repository for {@link Alert} reads and updates. */
public class DynamoDbAlertRepository implements AlertRepository {

  private static final String STATUS_INDEX = "status-createdAt-index";

  private final DynamoDbClient ddb;
  private final RiskTableNames tables;
  private final ObjectMapper objectMapper;

  public DynamoDbAlertRepository(
      DynamoDbClient ddb, RiskTableNames tables, ObjectMapper objectMapper) {
    this.ddb = ddb;
    this.tables = tables;
    this.objectMapper = objectMapper;
  }

  @Override
  public Optional<Alert> findById(UUID alertId) {
    GetItemResponse resp =
        ddb.getItem(
            GetItemRequest.builder()
                .tableName(tables.alert())
                .key(Map.of("alertId", AttributeValue.fromS(alertId.toString())))
                .consistentRead(true)
                .build());
    if (!resp.hasItem() || resp.item().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(DynamoDbMapper.fromAlertItem(resp.item()));
  }

  @Override
  public AlertPage listByStatus(
      AlertStatus status, Optional<RiskLevel> levelFilter, String cursor, int limit) {
    Map<String, AttributeValue> startKey = decodeCursor(cursor);
    List<Alert> collected = new ArrayList<>();

    do {
      QueryRequest.Builder req =
          QueryRequest.builder()
              .tableName(tables.alert())
              .indexName(STATUS_INDEX)
              .keyConditionExpression("#s = :st")
              .expressionAttributeNames(Map.of("#s", "status"))
              .scanIndexForward(false)
              .limit(limit - collected.size());

      Map<String, AttributeValue> values = new HashMap<>();
      values.put(":st", AttributeValue.fromS(status.name()));
      levelFilter.ifPresent(
          lvl -> {
            req.filterExpression("#lvl = :lvl")
                .expressionAttributeNames(Map.of("#s", "status", "#lvl", "level"));
            values.put(":lvl", AttributeValue.fromS(lvl.name()));
          });
      req.expressionAttributeValues(values);
      if (startKey != null && !startKey.isEmpty()) {
        req.exclusiveStartKey(startKey);
      }

      QueryResponse resp = ddb.query(req.build());
      for (Map<String, AttributeValue> item : resp.items()) {
        collected.add(DynamoDbMapper.fromAlertItem(item));
      }
      startKey = resp.hasLastEvaluatedKey() ? resp.lastEvaluatedKey() : null;
    } while (startKey != null && !startKey.isEmpty() && collected.size() < limit);

    String nextCursor = (startKey != null && !startKey.isEmpty()) ? encodeCursor(startKey) : null;
    return new AlertPage(collected, nextCursor);
  }

  @Override
  public void attachExplanation(UUID alertId, AlertExplanation explanation, Instant updatedAt) {
    ddb.updateItem(
        UpdateItemRequest.builder()
            .tableName(tables.alert())
            .key(Map.of("alertId", AttributeValue.fromS(alertId.toString())))
            .updateExpression("SET explanation = :exp, updatedAt = :upd")
            .expressionAttributeValues(
                Map.of(
                    ":exp", DynamoDbMapper.toExplanationAv(explanation),
                    ":upd", AttributeValue.fromS(updatedAt.toString())))
            .build());
  }

  @Override
  public Alert transitionStatus(
      UUID alertId,
      AlertStatus expectedCurrentStatus,
      AlertStatus newStatus,
      long expectedVersion,
      AlertStatusHistoryEntry historyEntry) {
    try {
      UpdateItemResponse resp =
          ddb.updateItem(
              UpdateItemRequest.builder()
                  .tableName(tables.alert())
                  .key(Map.of("alertId", AttributeValue.fromS(alertId.toString())))
                  .updateExpression(
                      "SET #s = :nextStatus, version = :nextVer, updatedAt = :upd, "
                          + "statusHistory = list_append(if_not_exists(statusHistory, :empty), :entry)")
                  .conditionExpression("version = :expectedVer AND #s = :expectedStatus")
                  .expressionAttributeNames(Map.of("#s", "status"))
                  .expressionAttributeValues(
                      Map.of(
                          ":nextStatus", AttributeValue.fromS(newStatus.name()),
                          ":nextVer", AttributeValue.fromN(Long.toString(expectedVersion + 1)),
                          ":upd", AttributeValue.fromS(historyEntry.at().toString()),
                          ":empty", AttributeValue.fromL(List.of()),
                          ":entry",
                              AttributeValue.fromL(
                                  List.of(DynamoDbMapper.toHistoryAv(historyEntry))),
                          ":expectedVer", AttributeValue.fromN(Long.toString(expectedVersion)),
                          ":expectedStatus", AttributeValue.fromS(expectedCurrentStatus.name())))
                  .returnValues(ReturnValue.ALL_NEW)
                  .build());
      return DynamoDbMapper.fromAlertItem(resp.attributes());
    } catch (ConditionalCheckFailedException ex) {
      throw DomainException.versionConflict("Concurrent modification on alert " + alertId);
    }
  }

  @Override
  public List<Alert> findByDate(LocalDate dateUtc) {
    List<Alert> results = new ArrayList<>();
    Map<String, AttributeValue> startKey = null;
    do {
      ScanRequest.Builder scan =
          ScanRequest.builder()
              .tableName(tables.alert())
              .filterExpression("createdDateUtc = :d")
              .expressionAttributeValues(Map.of(":d", AttributeValue.fromS(dateUtc.toString())));
      if (startKey != null && !startKey.isEmpty()) {
        scan.exclusiveStartKey(startKey);
      }
      ScanResponse resp = ddb.scan(scan.build());
      for (Map<String, AttributeValue> item : resp.items()) {
        results.add(DynamoDbMapper.fromAlertItem(item));
      }
      startKey = resp.hasLastEvaluatedKey() ? resp.lastEvaluatedKey() : null;
    } while (startKey != null && !startKey.isEmpty());
    return results;
  }

  private String encodeCursor(Map<String, AttributeValue> key) {
    try {
      Map<String, String> flat = new HashMap<>();
      key.forEach((k, v) -> flat.put(k, v.s()));
      String json = objectMapper.writeValueAsString(flat);
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(json.getBytes(StandardCharsets.UTF_8));
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to encode cursor", ex);
    }
  }

  private Map<String, AttributeValue> decodeCursor(String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return null;
    }
    try {
      byte[] decoded = Base64.getUrlDecoder().decode(cursor);
      Map<String, String> flat =
          objectMapper.readValue(decoded, new TypeReference<Map<String, String>>() {});
      Map<String, AttributeValue> key = new HashMap<>();
      flat.forEach((k, v) -> key.put(k, AttributeValue.fromS(v)));
      return key;
    } catch (IllegalArgumentException | IOException ex) {
      throw DomainException.validation("Invalid cursor parameter");
    }
  }
}
