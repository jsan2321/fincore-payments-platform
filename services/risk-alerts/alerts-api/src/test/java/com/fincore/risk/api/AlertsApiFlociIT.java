package com.fincore.risk.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fincore.risk.adapters.out.bedrock.StubAnalystQa;
import com.fincore.risk.adapters.out.bedrock.StubExplainer;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAlertRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbAssessmentRepository;
import com.fincore.risk.adapters.out.dynamodb.DynamoDbRiskTransactionAdapter;
import com.fincore.risk.adapters.out.dynamodb.RiskTableNames;
import com.fincore.risk.adapters.out.s3.S3ReportStorage;
import com.fincore.risk.api.security.CallerIdentity;
import com.fincore.risk.api.security.TokenAuthenticator;
import com.fincore.risk.application.AskAlertQuestionUseCase;
import com.fincore.risk.application.GenerateReportUseCase;
import com.fincore.risk.application.GetAssessmentUseCase;
import com.fincore.risk.application.ReviewAlertUseCase;
import com.fincore.risk.application.ScoreTransferUseCase;
import com.fincore.risk.domain.rules.RiskScoringEngine;
import com.fincore.risk.domain.scoring.RiskConfig;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.fincore.risk.domain.shared.DomainException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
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
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;

/** Integration tests for {@link AlertsApiHandler} against Floci DynamoDB + S3. */
class AlertsApiFlociIT {

  private static final GenericContainer<?> FLOCI =
      new GenericContainer<>("floci/floci:2.6.0")
          .withExposedPorts(4566)
          .waitingFor(Wait.forHttp("/_floci/init").forStatusCode(200));

  private static final ObjectMapper MAPPER =
      new ObjectMapper()
          .registerModule(new JavaTimeModule())
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

  private static AlertsApiHandler handler;
  private static ScoreTransferUseCase scoreUseCase;

  @BeforeAll
  static void setup() {
    FLOCI.start();
    URI endpoint = URI.create("http://" + FLOCI.getHost() + ":" + FLOCI.getMappedPort(4566));
    var creds = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));

    DynamoDbClient ddb =
        DynamoDbClient.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();
    S3Client s3 =
        S3Client.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(endpoint)
            .credentialsProvider(creds)
            .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
            .httpClientBuilder(UrlConnectionHttpClient.builder())
            .build();

    ddb.createTable(singleKey("ProcessedEvent", "eventId"));
    ddb.createTable(singleKey("RiskProfile", "accountId"));
    ddb.createTable(singleKey("RiskAssessment", "transferId"));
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
    s3.createBucket(CreateBucketRequest.builder().bucket("fincore-reports-local").build());

    RiskTableNames tables = RiskTableNames.defaults();
    DynamoDbRiskTransactionAdapter txAdapter = new DynamoDbRiskTransactionAdapter(ddb, tables);
    DynamoDbAlertRepository alertRepo = new DynamoDbAlertRepository(ddb, tables, MAPPER);
    DynamoDbAssessmentRepository assessmentRepo = new DynamoDbAssessmentRepository(ddb, tables);
    S3ReportStorage reportStorage =
        new S3ReportStorage(
            "us-east-1", endpoint.toString(), "fincore-reports-local", MAPPER, Clock.systemUTC());

    TokenAuthenticator stubAuth =
        header -> {
          if (header == null || !header.startsWith("Bearer ")) {
            throw DomainException.unauthenticated("Missing bearer token");
          }
          String token = header.substring("Bearer ".length());
          return switch (token) {
            case "analyst-jwt" -> new CallerIdentity("analyst-1", Set.of("ANALYST"));
            case "admin-jwt" -> new CallerIdentity("admin-1", Set.of("ADMIN"));
            case "customer-jwt" -> new CallerIdentity("cust-1", Set.of("CUSTOMER"));
            default -> throw DomainException.unauthenticated("Invalid token");
          };
        };

    handler =
        new AlertsApiHandler(
            stubAuth,
            new ReviewAlertUseCase(alertRepo, assessmentRepo, Clock.systemUTC()),
            new AskAlertQuestionUseCase(alertRepo, assessmentRepo, txAdapter, new StubAnalystQa()),
            new GetAssessmentUseCase(assessmentRepo),
            new GenerateReportUseCase(assessmentRepo, alertRepo, reportStorage, Clock.systemUTC()),
            MAPPER);

    scoreUseCase =
        new ScoreTransferUseCase(
            new RiskScoringEngine(RiskConfig.defaults(), Clock.systemUTC()),
            txAdapter,
            txAdapter,
            txAdapter,
            alertRepo,
            new StubExplainer(),
            Clock.systemUTC());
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
  @Tag("D5")
  void endToEndAlertLifecycleAuthorizationAndPresignedS3ReportWork() throws Exception {
    // 1. Seed history (5 normal daytime transfers) + suspicious nighttime burst -> HIGH alert
    UUID sourceId = UUID.randomUUID();
    UUID knownDest = UUID.randomUUID();
    Instant base = Instant.parse("2026-12-01T14:00:00Z");
    for (int i = 0; i < 5; i++) {
      scoreUseCase.score(
          new TransferSignal(
              UUID.randomUUID(),
              UUID.randomUUID(),
              "TRANSFER",
              sourceId,
              "owner-d5",
              knownDest,
              new BigDecimal("100.00"),
              "PEN",
              base.plusSeconds(i * 60L),
              "corr-hist-" + i));
    }

    UUID burstTransferId = UUID.randomUUID();
    Instant nightUtc = Instant.parse("2026-12-01T07:15:00Z"); // 02:15 Lima
    var highAssessment =
        scoreUseCase
            .score(
                new TransferSignal(
                    UUID.randomUUID(),
                    burstTransferId,
                    "TRANSFER",
                    sourceId,
                    "owner-d5",
                    UUID.randomUUID(),
                    new BigDecimal("12000.00"),
                    "PEN",
                    nightUtc,
                    "corr-burst"))
            .orElseThrow();
    assertThat(highAssessment.score()).isEqualTo(85); // UNUSUAL 40 + LARGE 20 + NEW 15 + ODD 10

    // 2. Auth guards: 401 unauthenticated, 403 customer
    assertThat(call("GET", "/v1/alerts", null, null, null).getStatusCode()).isEqualTo(401);
    assertThat(call("GET", "/v1/alerts", "customer-jwt", null, null).getStatusCode())
        .isEqualTo(403);

    // 3. List HIGH alerts & read assessment
    APIGatewayV2HTTPResponse listResp =
        call("GET", "/v1/alerts", "admin-jwt", Map.of("status", "OPEN", "level", "HIGH"), null);
    assertThat(listResp.getStatusCode()).isEqualTo(200);
    JsonNode listJson = MAPPER.readTree(listResp.getBody());
    String alertId = listJson.get("items").get(0).get("alertId").asText();

    APIGatewayV2HTTPResponse assessResp =
        call("GET", "/v1/risk/assessments/" + burstTransferId, "analyst-jwt", null, null);
    assertThat(assessResp.getStatusCode()).isEqualTo(200);
    assertThat(MAPPER.readTree(assessResp.getBody()).get("score").asInt()).isEqualTo(85);

    // 4. Get alert detail with explanation metadata
    APIGatewayV2HTTPResponse detailResp =
        call("GET", "/v1/alerts/" + alertId, "analyst-jwt", null, null);
    assertThat(detailResp.getStatusCode()).isEqualTo(200);
    JsonNode detail = MAPPER.readTree(detailResp.getBody());
    assertThat(detail.get("explanation").get("source").asText()).isEqualTo("TEMPLATE");
    assertThat(detail.get("explanation").get("promptVersion").asText())
        .isEqualTo("alert-explanation/v1");

    // 4b. Analyst Q&A (POST /v1/alerts/{id}/ask) RBAC, validation, 404, and grounded answer
    assertThat(
            call(
                    "POST",
                    "/v1/alerts/" + alertId + "/ask",
                    "customer-jwt",
                    null,
                    "{\"question\":\"Why was this flagged?\"}")
                .getStatusCode())
        .isEqualTo(403);
    assertThat(
            call(
                    "POST",
                    "/v1/alerts/" + alertId + "/ask",
                    "analyst-jwt",
                    null,
                    "{\"question\":\" \"}")
                .getStatusCode())
        .isEqualTo(400);
    assertThat(
            call(
                    "POST",
                    "/v1/alerts/" + UUID.randomUUID() + "/ask",
                    "analyst-jwt",
                    null,
                    "{\"question\":\"Why was this flagged?\"}")
                .getStatusCode())
        .isEqualTo(404);

    APIGatewayV2HTTPResponse askResp =
        call(
            "POST",
            "/v1/alerts/" + alertId + "/ask",
            "analyst-jwt",
            null,
            "{\"question\":\"Why did UNUSUAL_AMOUNT trigger?\"}");
    assertThat(askResp.getStatusCode()).isEqualTo(200);
    JsonNode askJson = MAPPER.readTree(askResp.getBody());
    assertThat(askJson.get("alertId").asText()).isEqualTo(alertId);
    assertThat(askJson.get("source").asText()).isEqualTo("TEMPLATE");
    assertThat(askJson.get("aiGenerated").asBoolean()).isFalse();
    assertThat(askJson.get("promptVersion").asText()).isEqualTo("alert-qa/v1");
    assertThat(askJson.get("answer").asText()).contains("UNUSUAL_AMOUNT");
    assertThat(askJson.get("disclaimer").asText()).isNotBlank();

    // 5. Role guard on PATCH (ADMIN -> 403) + optimistic locking + terminal note guard
    assertThat(
            call(
                    "PATCH",
                    "/v1/alerts/" + alertId,
                    "admin-jwt",
                    null,
                    "{\"status\":\"IN_REVIEW\",\"expectedVersion\":1}")
                .getStatusCode())
        .isEqualTo(403);

    APIGatewayV2HTTPResponse toReview =
        call(
            "PATCH",
            "/v1/alerts/" + alertId,
            "analyst-jwt",
            null,
            "{\"status\":\"IN_REVIEW\",\"expectedVersion\":1}");
    assertThat(toReview.getStatusCode()).isEqualTo(200);

    // Stale expectedVersion -> 409 VERSION_CONFLICT
    APIGatewayV2HTTPResponse stale =
        call(
            "PATCH",
            "/v1/alerts/" + alertId,
            "analyst-jwt",
            null,
            "{\"status\":\"CONFIRMED\",\"note\":\"Verified\",\"expectedVersion\":1}");
    assertThat(stale.getStatusCode()).isEqualTo(409);
    assertThat(MAPPER.readTree(stale.getBody()).get("code").asText()).isEqualTo("VERSION_CONFLICT");

    // Missing note on terminal state -> 400
    assertThat(
            call(
                    "PATCH",
                    "/v1/alerts/" + alertId,
                    "analyst-jwt",
                    null,
                    "{\"status\":\"CONFIRMED\",\"note\":\"\",\"expectedVersion\":2}")
                .getStatusCode())
        .isEqualTo(400);

    // Valid transition to CONFIRMED
    APIGatewayV2HTTPResponse confirmed =
        call(
            "PATCH",
            "/v1/alerts/" + alertId,
            "analyst-jwt",
            null,
            "{\"status\":\"CONFIRMED\",\"note\":\"Confirmed anomaly with owner\",\"expectedVersion\":2}");
    assertThat(confirmed.getStatusCode()).isEqualTo(200);
    assertThat(MAPPER.readTree(confirmed.getBody()).get("version").asLong()).isEqualTo(3L);

    // Re-transition after terminal -> 409 INVALID_STATE_TRANSITION
    APIGatewayV2HTTPResponse invalidAfterTerminal =
        call(
            "PATCH",
            "/v1/alerts/" + alertId,
            "analyst-jwt",
            null,
            "{\"status\":\"DISMISSED\",\"note\":\"test\",\"expectedVersion\":3}");
    assertThat(invalidAfterTerminal.getStatusCode()).isEqualTo(409);
    assertThat(MAPPER.readTree(invalidAfterTerminal.getBody()).get("code").asText())
        .isEqualTo("INVALID_STATE_TRANSITION");

    // 6. Generate daily S3 report & download via pre-signed URL
    String today = LocalDate.now(ZoneOffset.UTC).toString();
    APIGatewayV2HTTPResponse reportResp =
        call("POST", "/v1/reports", "analyst-jwt", null, "{\"date\":\"" + today + "\"}");
    assertThat(reportResp.getStatusCode()).isEqualTo(201);
    JsonNode reportJson = MAPPER.readTree(reportResp.getBody());
    assertThat(reportJson.get("transfersAssessed").asInt()).isEqualTo(6);
    assertThat(reportJson.get("alertsClosed").asInt()).isEqualTo(1);

    APIGatewayV2HTTPResponse presignResp =
        call("GET", "/v1/reports/" + today, "admin-jwt", null, null);
    assertThat(presignResp.getStatusCode()).isEqualTo(200);
    String url = MAPPER.readTree(presignResp.getBody()).get("downloadUrl").asText();

    HttpResponse<String> downloaded =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(downloaded.statusCode()).isEqualTo(200);
    assertThat(MAPPER.readTree(downloaded.body()).get("reportId").asText()).isEqualTo(today);
  }

  private static APIGatewayV2HTTPResponse call(
      String method, String path, String token, Map<String, String> query, String body) {
    Map<String, String> headers =
        token == null
            ? Map.of("X-Correlation-Id", "corr-test")
            : Map.of("Authorization", "Bearer " + token, "X-Correlation-Id", "corr-test");
    APIGatewayV2HTTPEvent event =
        APIGatewayV2HTTPEvent.builder()
            .withRawPath(path)
            .withHeaders(headers)
            .withQueryStringParameters(query)
            .withBody(body)
            .withRequestContext(
                APIGatewayV2HTTPEvent.RequestContext.builder()
                    .withHttp(
                        APIGatewayV2HTTPEvent.RequestContext.Http.builder()
                            .withMethod(method)
                            .withPath(path)
                            .build())
                    .build())
            .build();
    return handler.handleRequest(event, null);
  }
}
