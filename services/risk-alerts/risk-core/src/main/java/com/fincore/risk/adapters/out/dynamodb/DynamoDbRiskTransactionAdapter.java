package com.fincore.risk.adapters.out.dynamodb;

import com.fincore.risk.domain.alerts.Alert;
import com.fincore.risk.domain.ports.RiskProfileRepository;
import com.fincore.risk.domain.ports.RiskTransactionPort;
import com.fincore.risk.domain.ports.TrustedBeneficiaryRepository;
import com.fincore.risk.domain.scoring.BehaviorProfile;
import com.fincore.risk.domain.scoring.RiskAssessment;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

/** Atomic DynamoDB persistence for ProcessedEvent, RiskAssessment, RiskProfile, and OPEN Alert . */
public class DynamoDbRiskTransactionAdapter
    implements RiskProfileRepository, RiskTransactionPort, TrustedBeneficiaryRepository {

  private static final Duration PROCESSED_EVENT_TTL = Duration.ofDays(7);

  private final DynamoDbClient ddb;
  private final RiskTableNames tables;

  public DynamoDbRiskTransactionAdapter(DynamoDbClient ddb, RiskTableNames tables) {
    this.ddb = ddb;
    this.tables = tables;
  }

  @Override
  public Optional<BehaviorProfile> findByAccountId(String accountId) {
    GetItemResponse resp =
        ddb.getItem(
            GetItemRequest.builder()
                .tableName(tables.riskProfile())
                .key(Map.of("accountId", AttributeValue.fromS(accountId)))
                .consistentRead(true)
                .build());
    if (!resp.hasItem() || resp.item().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(DynamoDbMapper.fromProfileItem(resp.item()));
  }

  @Override
  public boolean commitAssessment(
      UUID eventId,
      Instant processedAt,
      long priorProfileVersion,
      BehaviorProfile updatedProfile,
      RiskAssessment assessment,
      Optional<Alert> alert) {
    long ttl = processedAt.plus(PROCESSED_EVENT_TTL).getEpochSecond();

    List<TransactWriteItem> items = new ArrayList<>(4);
    items.add(
        TransactWriteItem.builder()
            .put(
                Put.builder()
                    .tableName(tables.processedEvent())
                    .item(
                        Map.of(
                            "eventId", AttributeValue.fromS(eventId.toString()),
                            "processedAt", AttributeValue.fromS(processedAt.toString()),
                            "ttl", AttributeValue.fromN(Long.toString(ttl))))
                    .conditionExpression("attribute_not_exists(eventId)")
                    .build())
            .build());

    items.add(
        TransactWriteItem.builder()
            .put(
                Put.builder()
                    .tableName(tables.riskAssessment())
                    .item(DynamoDbMapper.toAssessmentItem(assessment))
                    .conditionExpression("attribute_not_exists(transferId)")
                    .build())
            .build());

    Put.Builder profilePut =
        Put.builder()
            .tableName(tables.riskProfile())
            .item(DynamoDbMapper.toProfileItem(updatedProfile, processedAt));
    if (priorProfileVersion == 0L) {
      profilePut.conditionExpression("attribute_not_exists(accountId)");
    } else {
      profilePut
          .conditionExpression("version = :expectedVer")
          .expressionAttributeValues(
              Map.of(":expectedVer", AttributeValue.fromN(Long.toString(priorProfileVersion))));
    }
    items.add(TransactWriteItem.builder().put(profilePut.build()).build());

    alert.ifPresent(
        a ->
            items.add(
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName(tables.alert())
                            .item(DynamoDbMapper.toAlertItem(a))
                            .conditionExpression("attribute_not_exists(alertId)")
                            .build())
                    .build()));

    try {
      ddb.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(items).build());
      return true;
    } catch (TransactionCanceledException ex) {
      if (isProcessedEventDuplicate(ex)) {
        return false;
      }
      throw ex;
    }
  }

  @Override
  public boolean markDepositProcessed(UUID eventId, Instant processedAt) {
    long ttl = processedAt.plus(PROCESSED_EVENT_TTL).getEpochSecond();
    try {
      ddb.putItem(
          PutItemRequest.builder()
              .tableName(tables.processedEvent())
              .item(
                  Map.of(
                      "eventId", AttributeValue.fromS(eventId.toString()),
                      "processedAt", AttributeValue.fromS(processedAt.toString()),
                      "ttl", AttributeValue.fromN(Long.toString(ttl))))
              .conditionExpression("attribute_not_exists(eventId)")
              .build());
      return true;
    } catch (ConditionalCheckFailedException ex) {
      return false;
    }
  }

  @Override
  public Set<UUID> findTrustedDestinations(String ownerId) {
    if (ownerId == null || ownerId.isBlank()) {
      return Set.of();
    }
    QueryResponse resp =
        ddb.query(
            QueryRequest.builder()
                .tableName(tables.trustedBeneficiary())
                .keyConditionExpression("ownerId = :owner")
                .expressionAttributeValues(Map.of(":owner", AttributeValue.fromS(ownerId)))
                .build());
    return resp.items().stream()
        .map(item -> UUID.fromString(item.get("destinationAccountId").s()))
        .collect(Collectors.toUnmodifiableSet());
  }

  private static boolean isProcessedEventDuplicate(TransactionCanceledException ex) {
    if (!ex.hasCancellationReasons() || ex.cancellationReasons().isEmpty()) {
      return false;
    }
    return "ConditionalCheckFailed".equals(ex.cancellationReasons().get(0).code());
  }
}
