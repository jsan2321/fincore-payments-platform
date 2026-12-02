package com.fincore.risk.adapters.out.dynamodb;

import com.fincore.risk.domain.ports.AssessmentRepository;
import com.fincore.risk.domain.scoring.RiskAssessment;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;

/** DynamoDB repository for {@link RiskAssessment} reads. */
public class DynamoDbAssessmentRepository implements AssessmentRepository {

  private final DynamoDbClient ddb;
  private final RiskTableNames tables;

  public DynamoDbAssessmentRepository(DynamoDbClient ddb, RiskTableNames tables) {
    this.ddb = ddb;
    this.tables = tables;
  }

  @Override
  public Optional<RiskAssessment> findByTransferId(UUID transferId) {
    GetItemResponse resp =
        ddb.getItem(
            GetItemRequest.builder()
                .tableName(tables.riskAssessment())
                .key(Map.of("transferId", AttributeValue.fromS(transferId.toString())))
                .consistentRead(true)
                .build());
    if (!resp.hasItem() || resp.item().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(DynamoDbMapper.fromAssessmentItem(resp.item()));
  }

  @Override
  public List<RiskAssessment> findByDate(LocalDate dateUtc) {
    List<RiskAssessment> results = new ArrayList<>();
    Map<String, AttributeValue> startKey = null;
    do {
      ScanRequest.Builder scan =
          ScanRequest.builder()
              .tableName(tables.riskAssessment())
              .filterExpression("assessedDateUtc = :d")
              .expressionAttributeValues(Map.of(":d", AttributeValue.fromS(dateUtc.toString())));
      if (startKey != null && !startKey.isEmpty()) {
        scan.exclusiveStartKey(startKey);
      }
      ScanResponse resp = ddb.scan(scan.build());
      for (Map<String, AttributeValue> item : resp.items()) {
        results.add(DynamoDbMapper.fromAssessmentItem(item));
      }
      startKey = resp.hasLastEvaluatedKey() ? resp.lastEvaluatedKey() : null;
    } while (startKey != null && !startKey.isEmpty());
    return results;
  }
}
