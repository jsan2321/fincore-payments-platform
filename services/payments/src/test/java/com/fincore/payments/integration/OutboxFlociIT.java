package com.fincore.payments.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fincore.payments.outbox.application.OutboxRelayService;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class OutboxFlociIT extends AbstractPostgresIntegrationTest {

  private static final GenericContainer<?> FLOCI =
      new GenericContainer<>("floci/floci:2.6.0")
          .withExposedPorts(4566)
          .waitingFor(Wait.forHttp("/_floci/init").forStatusCode(200));

  private static String queueUrl;
  private static SqsClient testSqsClient;

  static {
    FLOCI.start();
    String endpoint = "http://" + FLOCI.getHost() + ":" + FLOCI.getMappedPort(4566);
    testSqsClient =
        SqsClient.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(java.net.URI.create(endpoint))
            .credentialsProvider(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
            .build();
    queueUrl =
        testSqsClient
            .createQueue(CreateQueueRequest.builder().queueName("q-payments-to-risk").build())
            .queueUrl();
  }

  @DynamicPropertySource
  static void flociProps(DynamicPropertyRegistry registry) {
    String endpoint = "http://" + FLOCI.getHost() + ":" + FLOCI.getMappedPort(4566);
    registry.add("fincore.aws.endpoint-url", () -> endpoint);
    registry.add("fincore.outbox.queues.payments-to-risk", () -> queueUrl);
    registry.add("fincore.outbox.base-backoff-seconds", () -> "0");
    registry.add("fincore.outbox.max-attempts", () -> "5");
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcClient jdbc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private OutboxRelayService relayService;

  @AfterEach
  void verifyReconciliation() {
    LedgerReconciliationAssertions.assertZeroDiscrepancies(jdbc);
  }

  @Test
  @Tag("TS-05")
  @Tag("TS-18")
  @Tag("D3")
  @DisplayName(
      "TS-05 & D3: Transfer succeeds with Floci paused, row stays PENDING, publishes on recovery with same eventId")
  void outboxToleratesSqsOutageAndPublishesOnRecovery() throws Exception {
    String aliceJwt = mintToken("alice-outbox-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-outbox-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-outbox-" + UUID.randomUUID(), "ADMIN");

    UUID aliceId = openAccount(aliceJwt);
    String bobNumber = openAccountNumber(bobJwt);
    deposit(adminJwt, accountNumber(aliceId), "200.00");

    // Flush deposit event so queue starts clean
    relayService.relayOnce();
    drainQueue();

    // Pause Floci to simulate SQS outage
    FLOCI.getDockerClient().pauseContainerCmd(FLOCI.getContainerId()).exec();
    UUID transferId;
    UUID eventId;
    try {
      String corrId = "outbox-corr-" + UUID.randomUUID();
      MvcResult res =
          mockMvc
              .perform(
                  post("/v1/transfers")
                      .header("Authorization", "Bearer " + aliceJwt)
                      .header("Idempotency-Key", "outbox-key-" + UUID.randomUUID())
                      .header("X-Correlation-Id", corrId)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          """
                          {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"60.00","currency":"PEN"}
                          """
                              .formatted(aliceId, bobNumber)))
              .andExpect(status().isCreated())
              .andReturn();
      transferId =
          UUID.fromString(
              objectMapper
                  .readTree(res.getResponse().getContentAsString())
                  .get("transferId")
                  .asText());

      // Attempt relay while Floci is paused -> fails cleanly and keeps PENDING with attempts = 1
      int published = relayService.relayOnce();
      assertThat(published).isZero();

      String status =
          jdbc.sql(
                  "SELECT status FROM payments.outbox_events WHERE (payload->'payload'->>'transferId')::uuid = :tid")
              .param("tid", transferId)
              .query(String.class)
              .single();
      Integer attempts =
          jdbc.sql(
                  "SELECT attempts FROM payments.outbox_events WHERE (payload->'payload'->>'transferId')::uuid = :tid")
              .param("tid", transferId)
              .query(Integer.class)
              .single();
      eventId =
          jdbc.sql(
                  "SELECT event_id FROM payments.outbox_events WHERE (payload->'payload'->>'transferId')::uuid = :tid")
              .param("tid", transferId)
              .query(UUID.class)
              .single();
      assertThat(status).isEqualTo("PENDING");
      assertThat(attempts).isEqualTo(1);
    } finally {
      FLOCI.getDockerClient().unpauseContainerCmd(FLOCI.getContainerId()).exec();
    }

    // Recover: next_attempt_at <= NOW() (base backoff = 0s in test), relay publishes with SAME
    // eventId
    int recovered = relayService.relayOnce();
    assertThat(recovered).isGreaterThanOrEqualTo(1);

    String statusAfter =
        jdbc.sql("SELECT status FROM payments.outbox_events WHERE event_id = :eid")
            .param("eid", eventId)
            .query(String.class)
            .single();
    assertThat(statusAfter).isEqualTo("PUBLISHED");

    List<Message> messages =
        testSqsClient
            .receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(10)
                    .waitTimeSeconds(2)
                    .build())
            .messages();
    assertThat(messages).isNotEmpty();

    JsonNode delivered = null;
    for (Message m : messages) {
      JsonNode node = objectMapper.readTree(m.body());
      if (eventId.toString().equals(node.get("eventId").asText())) {
        delivered = node;
      }
    }
    assertThat(delivered).isNotNull();
    assertThat(delivered.get("payload").get("transferId").asText())
        .isEqualTo(transferId.toString());

    // Validate real delivered SQS message against JSON Schemas (TS-18)
    SchemaRegistry registry =
        SchemaRegistry.withDefaultDialect(
            SpecificationVersion.DRAFT_2020_12,
            b ->
                b.schemaRegistryConfig(
                    SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));
    Schema envSchema =
        registry.getSchema(
            Files.readString(Path.of("../../contracts/events/envelope.v1.schema.json")));
    Schema payloadSchema =
        registry.getSchema(
            Files.readString(Path.of("../../contracts/events/TransferCompleted/v1.schema.json")));
    assertThat(envSchema.validate(delivered)).isEmpty();
    assertThat(payloadSchema.validate(delivered.get("payload"))).isEmpty();
  }

  private void drainQueue() {
    List<Message> msgs;
    do {
      msgs =
          testSqsClient
              .receiveMessage(
                  ReceiveMessageRequest.builder()
                      .queueUrl(queueUrl)
                      .maxNumberOfMessages(10)
                      .build())
              .messages();
      for (Message m : msgs) {
        testSqsClient.deleteMessage(b -> b.queueUrl(queueUrl).receiptHandle(m.receiptHandle()));
      }
    } while (!msgs.isEmpty());
  }

  private UUID openAccount(String jwt) throws Exception {
    MvcResult res =
        mockMvc
            .perform(post("/v1/accounts").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isCreated())
            .andReturn();
    return UUID.fromString(
        objectMapper.readTree(res.getResponse().getContentAsString()).get("accountId").asText());
  }

  private String openAccountNumber(String jwt) throws Exception {
    MvcResult res =
        mockMvc
            .perform(post("/v1/accounts").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isCreated())
            .andReturn();
    return objectMapper
        .readTree(res.getResponse().getContentAsString())
        .get("accountNumber")
        .asText();
  }

  private String accountNumber(UUID accountId) {
    return jdbc.sql("SELECT account_number FROM payments.account_registry WHERE account_id = :id")
        .param("id", accountId)
        .query(String.class)
        .single();
  }

  private void deposit(String adminJwt, String destNumber, String amount) throws Exception {
    mockMvc
        .perform(
            post("/v1/deposits")
                .header("Authorization", "Bearer " + adminJwt)
                .header("Idempotency-Key", "dep-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"destinationAccountNumber":"%s","amount":"%s","currency":"PEN"}
                    """
                        .formatted(destNumber, amount)))
        .andExpect(status().isCreated());
  }
}
