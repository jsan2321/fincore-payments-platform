package com.fincore.risk.scorer;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAlertRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAssessmentRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbRiskTransactionAdapter;
import com.fincore.risk.adapters.out.dynamodb.RiskTableNames;
import com.fincore.risk.domain.alerts.AlertStatus;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;
import com.fincore.risk.domain.scoring.RiskLevel;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/** Integration tests for {@link RiskScorerHandler} against Floci. */
class RiskScorerFlociIT {

  private static final GenericContainer<?> FLOCI =
      new GenericContainer<>("floci/floci:2.6.0")
          .withExposedPorts(4566)
          .waitingFor(Wait.forHttp("/_floci/init").forStatusCode(200));

  private static DynamoDbClient ddb;
  private static SqsClient sqs;
  private static String queueUrl;
  private static String dlqUrl;
  private static RiskScorerHandler handler;
  private static DynamoDbRiskTransactionAdapter txAdapter;
  private static DynamoDbAlertRepository alertRepo;
  private static DynamoDbAssessmentRepository assessmentRepo;

  @BeforeAll
  static void setup() {
    FLOCI.start();
    URI endpoint = URI.create("http://" + FLOCI.getHost() + ":" + FLOCI.getMappedPort(4566));
    var creds = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));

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

    createTables();

    dlqUrl =
        sqs.createQueue(CreateQueueRequest.builder().queueName("q-payments-to-risk-dlq").build())
            .queueUrl();
    String dlqArn =
        sqs.getQueueAttributes(
                GetQueueAttributesRequest.builder()
                    .queueUrl(dlqUrl)
                    .attributeNames(QueueAttributeName.QUEUE_ARN)
                    .build())
            .attributes()
            .get(QueueAttributeName.QUEUE_ARN);
    queueUrl =
        sqs.createQueue(
                CreateQueueRequest.builder()
                    .queueName("q-payments-to-risk")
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

    RiskScorerConfig config =
        RiskScorerConfig.fromMap(
            Map.of(
                "AWS_REGION",
                "us-east-1",
                "AWS_ENDPOINT_URL",
                endpoint.toString(),
                "SQS_PAYMENTS_TO_RISK_URL",
                queueUrl,
                "RISK_ALERT_THRESHOLD",
                "35"));

    handler = new RiskScorerHandler(config);
    ObjectMapper mapper =
        new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    txAdapter = new DynamoDbRiskTransactionAdapter(ddb, RiskTableNames.defaults());
    alertRepo = new DynamoDbAlertRepository(ddb, RiskTableNames.defaults(), mapper);
    assessmentRepo = new DynamoDbAssessmentRepository(ddb, RiskTableNames.defaults());
  }

  private static void createTables() {
    ddb.createTable(singleKey("ProcessedEvent", "eventId"));
    ddb.createTable(singleKey("RiskProfile", "accountId"));
    ddb.createTable(singleKey("RiskAssessment", "transferId"));
    ddb.createTable(
        CreateTableRequest.builder()
            .tableName("TrustedBeneficiary")
            .attributeDefinitions(
                AttributeDefinition.builder()
                    .attributeName("ownerId")
                    .attributeType(ScalarAttributeType.S)
                    .build(),
                AttributeDefinition.builder()
                    .attributeName("destinationAccountId")
                    .attributeType(ScalarAttributeType.S)
                    .build())
            .keySchema(
                KeySchemaElement.builder().attributeName("ownerId").keyType(KeyType.HASH).build(),
                KeySchemaElement.builder()
                    .attributeName("destinationAccountId")
                    .keyType(KeyType.RANGE)
                    .build())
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
  }

  private static CreateTableRequest singleKey(String table, String pk) {
    return CreateTableRequest.builder()
        .tableName(table)
        .attributeDefinitions(
            AttributeDefinition.builder()
                .attributeName(pk)
                .attributeType(ScalarAttributeType.S)
                .build())
        .keySchema(KeySchemaElement.builder().attributeName(pk).keyType(KeyType.HASH).build())
        .billingMode(BillingMode.PAY_PER_REQUEST)
        .build();
  }

  @Test
  @Tag("TS-08")
  void duplicateEventProducesSingleAssessmentAlertAndProfileUpdate() {
    UUID eventId = UUID.randomUUID();
    UUID transferId = UUID.randomUUID();
    UUID srcAccount = UUID.randomUUID();
    UUID destAccount = UUID.randomUUID();
    // 07:00Z = 02:00 Lima (ODD_HOURS 10) + LARGE_AMOUNT 20 + NEW_BENEFICIARY 15 = 45 (>= 35 alert)
    String body =
        eventJson(
            eventId,
            transferId,
            "TRANSFER",
            srcAccount,
            destAccount,
            "12000.00",
            "2026-12-01T07:00:00Z");

    SQSEvent.SQSMessage msg1 = sqsMsg("msg-1", body);
    SQSEvent.SQSMessage msg2 = sqsMsg("msg-2", body);

    SQSEvent first = new SQSEvent();
    first.setRecords(List.of(msg1));
    assertThat(handler.handleRequest(first, null).getBatchItemFailures()).isEmpty();

    // Redeliver exact same eventId
    SQSEvent second = new SQSEvent();
    second.setRecords(List.of(msg2));
    assertThat(handler.handleRequest(second, null).getBatchItemFailures()).isEmpty();

    var profile = txAdapter.findByAccountId(srcAccount.toString()).orElseThrow();
    assertThat(profile.transferCount()).isEqualTo(1L);

    var assessment = assessmentRepo.findByTransferId(transferId).orElseThrow();
    assertThat(assessment.score()).isEqualTo(45);
    assertThat(assessment.level()).isEqualTo(RiskLevel.MEDIUM);

    var openAlerts =
        alertRepo.listByStatus(AlertStatus.OPEN, Optional.empty(), null, 50).items().stream()
            .filter(a -> a.transferId().equals(transferId))
            .toList();
    assertThat(openAlerts).hasSize(1);
    assertThat(openAlerts.get(0).explanation().status()).isEqualTo(ExplanationStatus.READY);
    assertThat(openAlerts.get(0).explanation().source()).isEqualTo(ExplanationSource.TEMPLATE);
  }

  @Test
  void depositEventSkipsScoringAndProfileUpdate() {
    UUID eventId = UUID.randomUUID();
    UUID transferId = UUID.randomUUID();
    UUID srcAccount = UUID.randomUUID();
    UUID destAccount = UUID.randomUUID();
    String body =
        eventJson(
            eventId,
            transferId,
            "DEPOSIT",
            srcAccount,
            destAccount,
            "50000.00",
            "2026-12-01T07:00:00Z");

    SQSEvent event = new SQSEvent();
    event.setRecords(List.of(sqsMsg("dep-1", body)));
    assertThat(handler.handleRequest(event, null).getBatchItemFailures()).isEmpty();

    assertThat(assessmentRepo.findByTransferId(transferId)).isEmpty();
    assertThat(txAdapter.findByAccountId(srcAccount.toString())).isEmpty();
  }

  @Test
  @Tag("TS-09")
  void partialBatchFailureAndDlqRedriveAfterFiveFailures() throws InterruptedException {
    UUID goodEventId = UUID.randomUUID();
    UUID goodTransferId = UUID.randomUUID();
    String goodBody =
        eventJson(
            goodEventId,
            goodTransferId,
            "TRANSFER",
            UUID.randomUUID(),
            UUID.randomUUID(),
            "100.00",
            "2026-12-01T15:00:00Z");

    // 1) Partial batch failure check on handler
    SQSEvent batch = new SQSEvent();
    batch.setRecords(List.of(sqsMsg("good-1", goodBody), sqsMsg("bad-1", "{\"broken\":true}")));
    SQSBatchResponse batchResp = handler.handleRequest(batch, null);
    assertThat(batchResp.getBatchItemFailures()).hasSize(1);
    assertThat(batchResp.getBatchItemFailures().get(0).getItemIdentifier()).isEqualTo("bad-1");
    assertThat(assessmentRepo.findByTransferId(goodTransferId)).isPresent();

    // 2) Live SQS poll redrive check -> poison message lands in DLQ after 5 attempts
    String poisonBody = "{\"invalidEnvelope\":123}";
    sqs.sendMessage(
        SendMessageRequest.builder().queueUrl(queueUrl).messageBody(poisonBody).build());

    for (int attempt = 0; attempt < 6; attempt++) {
      LocalSqsPoller.pollOnce(sqs, queueUrl, handler);
      Thread.sleep(1100L);
    }

    List<Message> dlqMessages =
        sqs.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(dlqUrl)
                    .maxNumberOfMessages(5)
                    .waitTimeSeconds(3)
                    .build())
            .messages();
    assertThat(dlqMessages).extracting(Message::body).contains(poisonBody);
  }

  private static SQSEvent.SQSMessage sqsMsg(String id, String body) {
    SQSEvent.SQSMessage msg = new SQSEvent.SQSMessage();
    msg.setMessageId(id);
    msg.setBody(body);
    return msg;
  }

  private static String eventJson(
      UUID eventId,
      UUID transferId,
      String transferType,
      UUID sourceAccountId,
      UUID destAccountId,
      String amount,
      String completedAt) {
    return """
        {
          "eventId": "%s",
          "eventType": "TransferCompleted",
          "eventVersion": 1,
          "occurredAt": "%s",
          "correlationId": "corr-%s",
          "producer": "payments-service",
          "payload": {
            "transferId": "%s",
            "transferType": "%s",
            "sourceAccountId": "%s",
            "sourceOwnerId": "owner-local",
            "destinationAccountId": "%s",
            "amount": "%s",
            "currency": "PEN",
            "completedAt": "%s"
          }
        }
        """
        .formatted(
            eventId,
            completedAt,
            eventId,
            transferId,
            transferType,
            sourceAccountId,
            destAccountId,
            amount,
            completedAt);
  }
}
