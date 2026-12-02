package com.fincore.risk.spike;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTimeToLiveRequest;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.TimeToLiveSpecification;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateTimeToLiveRequest;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * M2.1 Floci compatibility spike: verifies DynamoDB transactions, conditional updates, GSI queries,
 * TTL, SQS DLQ redrive, and S3 pre-signed URLs against floci/floci:2.6.0.
 */
@Tag("M2.1")
class FlociSpikeIT {

  private static final GenericContainer<?> FLOCI =
      new GenericContainer<>("floci/floci:2.6.0")
          .withExposedPorts(4566)
          .waitingFor(Wait.forHttp("/_floci/init").forStatusCode(200));

  private static URI endpoint;
  private static StaticCredentialsProvider creds;
  private static DynamoDbClient ddb;
  private static SqsClient sqs;
  private static S3Client s3;
  private static S3Presigner s3Presigner;

  @BeforeAll
  static void startFloci() {
    FLOCI.start();
    endpoint = URI.create("http://" + FLOCI.getHost() + ":" + FLOCI.getMappedPort(4566));
    creds = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));

    ddb =
        DynamoDbClient.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();

    sqs =
        SqsClient.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();

    S3Configuration s3Config = S3Configuration.builder().pathStyleAccessEnabled(true).build();
    s3 =
        S3Client.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .serviceConfiguration(s3Config)
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();

    s3Presigner =
        S3Presigner.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .serviceConfiguration(s3Config)
            .build();

    bootstrapResources();
  }

  private static void bootstrapResources() {
    ddb.createTable(
        CreateTableRequest.builder()
            .tableName("ProcessedEvent")
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("eventId")
                    .attributeType(ScalarAttributeType.S)
                    .build())
            .keySchema(
                KeySchemaElement.builder().attributeName("eventId").keyType(KeyType.HASH).build())
            .billingMode(BillingMode.PAY_PER_REQUEST)
            .build());

    ddb.updateTimeToLive(
        UpdateTimeToLiveRequest.builder()
            .tableName("ProcessedEvent")
            .timeToLiveSpecification(
                TimeToLiveSpecification.builder().enabled(true).attributeName("ttl").build())
            .build());

    ddb.createTable(
        CreateTableRequest.builder()
            .tableName("RiskProfile")
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("accountId")
                    .attributeType(ScalarAttributeType.S)
                    .build())
            .keySchema(
                KeySchemaElement.builder().attributeName("accountId").keyType(KeyType.HASH).build())
            .billingMode(BillingMode.PAY_PER_REQUEST)
            .build());

    ddb.createTable(
        CreateTableRequest.builder()
            .tableName("Alert")
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("alertId")
                    .attributeType(ScalarAttributeType.S)
                    .build(),
                AttributeDefinition.builder()
                    .attributeName("status")
                    .attributeType(ScalarAttributeType.S)
                    .build(),
                AttributeDefinition.builder()
                    .attributeName("createdAt")
                    .attributeType(ScalarAttributeType.S)
                    .build())
            .keySchema(
                KeySchemaElement.builder().attributeName("alertId").keyType(KeyType.HASH).build())
            .globalSecondaryIndexes(
                GlobalSecondaryIndex.builder()
                    .indexName("status-createdAt-index")
                    .keySchema(
                        KeySchemaElement.builder()
                            .attributeName("status")
                            .keyType(KeyType.HASH)
                            .build(),
                        KeySchemaElement.builder()
                            .attributeName("createdAt")
                            .keyType(KeyType.RANGE)
                            .build())
                    .projection(Projection.builder().projectionType(ProjectionType.ALL).build())
                    .build())
            .billingMode(BillingMode.PAY_PER_REQUEST)
            .build());

    ddb.createTable(
        CreateTableRequest.builder()
            .tableName("AiUsageCounter")
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("dateUtc")
                    .attributeType(ScalarAttributeType.S)
                    .build())
            .keySchema(
                KeySchemaElement.builder().attributeName("dateUtc").keyType(KeyType.HASH).build())
            .billingMode(BillingMode.PAY_PER_REQUEST)
            .build());

    s3.createBucket(CreateBucketRequest.builder().bucket("fincore-reports-local").build());
  }

  @Test
  void dynamoDbTransactWriteItemsConditionalPutAndDuplicateReasonWork() {
    String eventId = UUID.randomUUID().toString();
    String accountId = UUID.randomUUID().toString();
    String alertId = UUID.randomUUID().toString();

    TransactWriteItemsRequest tx =
        TransactWriteItemsRequest.builder()
            .transactItems(
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName("ProcessedEvent")
                            .item(
                                Map.of(
                                    "eventId",
                                    AttributeValue.fromS(eventId),
                                    "ttl",
                                    AttributeValue.fromN(
                                        String.valueOf(
                                            Instant.now()
                                                .plus(Duration.ofDays(7))
                                                .getEpochSecond()))))
                            .conditionExpression("attribute_not_exists(eventId)")
                            .build())
                    .build(),
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName("RiskProfile")
                            .item(
                                Map.of(
                                    "accountId",
                                    AttributeValue.fromS(accountId),
                                    "transferCount",
                                    AttributeValue.fromN("1")))
                            .build())
                    .build(),
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName("Alert")
                            .item(
                                Map.of(
                                    "alertId", AttributeValue.fromS(alertId),
                                    "status", AttributeValue.fromS("OPEN"),
                                    "createdAt", AttributeValue.fromS("2026-12-01T10:00:00Z"),
                                    "version", AttributeValue.fromN("1")))
                            .conditionExpression("attribute_not_exists(alertId)")
                            .build())
                    .build())
            .build();

    ddb.transactWriteItems(tx);

    // Replay same eventId -> must fail atomically with ConditionalCheckFailed on item 0
    assertThatThrownBy(() -> ddb.transactWriteItems(tx))
        .isInstanceOf(TransactionCanceledException.class)
        .satisfies(
            ex -> {
              TransactionCanceledException tce = (TransactionCanceledException) ex;
              List<CancellationReason> reasons = tce.cancellationReasons();
              assertThat(reasons).isNotEmpty();
              assertThat(reasons.get(0).code()).isEqualTo("ConditionalCheckFailed");
            });

    var ttlDesc =
        ddb.describeTimeToLive(
            DescribeTimeToLiveRequest.builder().tableName("ProcessedEvent").build());
    assertThat(ttlDesc.timeToLiveDescription().attributeName()).isEqualTo("ttl");
  }

  @Test
  void dynamoDbGsiQueryAndOptimisticLockAndDailyCapWork() {
    String a1 = UUID.randomUUID().toString();
    String a2 = UUID.randomUUID().toString();

    TransactWriteItemsRequest seedAlerts =
        TransactWriteItemsRequest.builder()
            .transactItems(
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName("Alert")
                            .item(
                                Map.of(
                                    "alertId", AttributeValue.fromS(a1),
                                    "status", AttributeValue.fromS("IN_REVIEW"),
                                    "createdAt", AttributeValue.fromS("2026-12-01T11:00:00Z"),
                                    "version", AttributeValue.fromN("1")))
                            .build())
                    .build(),
                TransactWriteItem.builder()
                    .put(
                        Put.builder()
                            .tableName("Alert")
                            .item(
                                Map.of(
                                    "alertId", AttributeValue.fromS(a2),
                                    "status", AttributeValue.fromS("IN_REVIEW"),
                                    "createdAt", AttributeValue.fromS("2026-12-01T12:00:00Z"),
                                    "version", AttributeValue.fromN("1")))
                            .build())
                    .build())
            .build();
    ddb.transactWriteItems(seedAlerts);

    // GSI query newest first with pagination limit=1
    QueryResponse page1 =
        ddb.query(
            QueryRequest.builder()
                .tableName("Alert")
                .indexName("status-createdAt-index")
                .keyConditionExpression("#s = :st")
                .expressionAttributeNames(Map.of("#s", "status"))
                .expressionAttributeValues(Map.of(":st", AttributeValue.fromS("IN_REVIEW")))
                .scanIndexForward(false)
                .limit(1)
                .build());
    assertThat(page1.items()).hasSize(1);
    assertThat(page1.items().get(0).get("alertId").s()).isEqualTo(a2);
    assertThat(page1.lastEvaluatedKey()).isNotEmpty();

    QueryResponse page2 =
        ddb.query(
            QueryRequest.builder()
                .tableName("Alert")
                .indexName("status-createdAt-index")
                .keyConditionExpression("#s = :st")
                .expressionAttributeNames(Map.of("#s", "status"))
                .expressionAttributeValues(Map.of(":st", AttributeValue.fromS("IN_REVIEW")))
                .scanIndexForward(false)
                .exclusiveStartKey(page1.lastEvaluatedKey())
                .limit(1)
                .build());
    assertThat(page2.items()).hasSize(1);
    assertThat(page2.items().get(0).get("alertId").s()).isEqualTo(a1);

    // Optimistic lock update on Alert (v1 -> v2, then stale v1 fails)
    UpdateItemRequest lockUpdate =
        UpdateItemRequest.builder()
            .tableName("Alert")
            .key(Map.of("alertId", AttributeValue.fromS(a2)))
            .updateExpression("SET #s = :newStatus, version = :nextVer")
            .conditionExpression("version = :expectedVer")
            .expressionAttributeNames(Map.of("#s", "status"))
            .expressionAttributeValues(
                Map.of(
                    ":newStatus", AttributeValue.fromS("CONFIRMED"),
                    ":nextVer", AttributeValue.fromN("2"),
                    ":expectedVer", AttributeValue.fromN("1")))
            .build();
    ddb.updateItem(lockUpdate);
    assertThatThrownBy(() -> ddb.updateItem(lockUpdate))
        .isInstanceOf(ConditionalCheckFailedException.class);

    // Daily cap atomic increment (cap = 2)
    String dateKey = "2026-12-01";
    UpdateItemRequest inc =
        UpdateItemRequest.builder()
            .tableName("AiUsageCounter")
            .key(Map.of("dateUtc", AttributeValue.fromS(dateKey)))
            .updateExpression("SET #c = if_not_exists(#c, :zero) + :one")
            .conditionExpression("attribute_not_exists(#c) OR #c < :cap")
            .expressionAttributeNames(Map.of("#c", "count"))
            .expressionAttributeValues(
                Map.of(
                    ":zero", AttributeValue.fromN("0"),
                    ":one", AttributeValue.fromN("1"),
                    ":cap", AttributeValue.fromN("2")))
            .build();
    ddb.updateItem(inc);
    ddb.updateItem(inc);
    assertThatThrownBy(() -> ddb.updateItem(inc))
        .isInstanceOf(ConditionalCheckFailedException.class);
  }

  @Test
  void sqsRedriveMovesPoisonMessageToDlqAfterFiveReceives() {
    String dlqUrl =
        sqs.createQueue(CreateQueueRequest.builder().queueName("spike-dlq").build()).queueUrl();
    String dlqArn =
        sqs.getQueueAttributes(
                GetQueueAttributesRequest.builder()
                    .queueUrl(dlqUrl)
                    .attributeNames(QueueAttributeName.QUEUE_ARN)
                    .build())
            .attributes()
            .get(QueueAttributeName.QUEUE_ARN);

    String mainUrl =
        sqs.createQueue(
                CreateQueueRequest.builder()
                    .queueName("spike-main")
                    .attributes(
                        Map.of(
                            QueueAttributeName.VISIBILITY_TIMEOUT,
                            "1",
                            QueueAttributeName.REDRIVE_POLICY,
                            "{\"deadLetterTargetArn\":\""
                                + dlqArn
                                + "\",\"maxReceiveCount\":\"5\"}"))
                    .build())
            .queueUrl();

    sqs.sendMessage(
        SendMessageRequest.builder().queueUrl(mainUrl).messageBody("{\"bad\":true}").build());

    for (int i = 0; i < 5; i++) {
      List<Message> received =
          sqs.receiveMessage(
                  ReceiveMessageRequest.builder()
                      .queueUrl(mainUrl)
                      .maxNumberOfMessages(1)
                      .waitTimeSeconds(3)
                      .build())
              .messages();
      assertThat(received).as("Attempt %d should receive message", i + 1).hasSize(1);
    }

    // 6th poll triggers redrive into DLQ on standard SQS / Floci
    List<Message> afterMax =
        sqs.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(mainUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(2)
                    .build())
            .messages();
    assertThat(afterMax).isEmpty();

    List<Message> dlqMessages =
        sqs.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(dlqUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(3)
                    .build())
            .messages();
    assertThat(dlqMessages).hasSize(1);
    assertThat(dlqMessages.get(0).body()).isEqualTo("{\"bad\":true}");
  }

  @Test
  void s3UploadAndPresignedDownloadUrlWork() throws Exception {
    String payload = "{\"date\":\"2026-12-01\",\"transfersAssessed\":3}";
    s3.putObject(
        PutObjectRequest.builder()
            .bucket("fincore-reports-local")
            .key("reports/2026-12-01.json")
            .contentType("application/json")
            .build(),
        RequestBody.fromString(payload, StandardCharsets.UTF_8));

    var presigned =
        s3Presigner.presignGetObject(
            GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(15))
                .getObjectRequest(
                    GetObjectRequest.builder()
                        .bucket("fincore-reports-local")
                        .key("reports/2026-12-01.json")
                        .build())
                .build());

    HttpResponse<String> resp =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(presigned.url().toURI()).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(resp.statusCode()).isEqualTo(200);
    assertThat(resp.body()).isEqualTo(payload);
  }
}
