package com.fincore.risk.adapters.out.dynamodb;

import com.fincore.risk.domain.ports.DailyCapPort;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

/** Atomic Bedrock daily quota enforcer using DynamoDB {@code AiUsageCounter}. */
public class DynamoDbDailyCapAdapter implements DailyCapPort {

  private final DynamoDbClient ddb;
  private final String counterTableName;

  public DynamoDbDailyCapAdapter(DynamoDbClient ddb, String counterTableName) {
    this.ddb = ddb;
    this.counterTableName = counterTableName;
  }

  @Override
  public boolean tryConsumeQuota(LocalDate dateUtc, int cap) {
    if (cap <= 0) {
      return false;
    }
    long ttl = dateUtc.plusDays(3).atStartOfDay().toEpochSecond(ZoneOffset.UTC);
    try {
      ddb.updateItem(
          UpdateItemRequest.builder()
              .tableName(counterTableName)
              .key(Map.of("dateUtc", AttributeValue.fromS(dateUtc.toString())))
              .updateExpression("SET #c = if_not_exists(#c, :zero) + :one, #ttl = :ttl")
              .conditionExpression("attribute_not_exists(#c) OR #c < :cap")
              .expressionAttributeNames(Map.of("#c", "count", "#ttl", "ttl"))
              .expressionAttributeValues(
                  Map.of(
                      ":zero", AttributeValue.fromN("0"),
                      ":one", AttributeValue.fromN("1"),
                      ":cap", AttributeValue.fromN(Integer.toString(cap)),
                      ":ttl",
                          AttributeValue.fromN(
                              Long.toString(ttl + Duration.ofHours(1).toSeconds()))))
              .build());
      return true;
    } catch (ConditionalCheckFailedException ex) {
      return false;
    }
  }
}
