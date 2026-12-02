package com.fincore.payments.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.fincore.payments.outbox.application.OutboxService;
import com.fincore.payments.outbox.domain.TransferCompletedPayload;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SchemaRegistryConfig;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Validates FinCore event JSON Schemas, fixtures, and OutboxService producer output (TS-18). */
@Tag("TS-18")
class EventContractSchemaTest {

  private static final Path CONTRACTS_ROOT = Path.of("../../contracts/events");
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final SchemaRegistry REGISTRY =
      SchemaRegistry.withDefaultDialect(
          SpecificationVersion.DRAFT_2020_12,
          builder ->
              builder.schemaRegistryConfig(
                  SchemaRegistryConfig.builder().formatAssertionsEnabled(true).build()));

  @ParameterizedTest
  @ValueSource(strings = {"TransferCompleted", "AccountOpened", "AccountStatusChanged"})
  void validFixturesMatchEnvelopeAndPayloadSchemas(String eventType) throws IOException {
    Schema envelopeSchema = loadSchema(CONTRACTS_ROOT.resolve("envelope.v1.schema.json"));
    Schema payloadSchema = loadSchema(CONTRACTS_ROOT.resolve(eventType).resolve("v1.schema.json"));

    Path examplesDir = CONTRACTS_ROOT.resolve(eventType).resolve("examples");
    try (Stream<Path> files = Files.list(examplesDir)) {
      List<Path> validFiles =
          files.filter(p -> p.getFileName().toString().startsWith("valid-")).toList();
      assertThat(validFiles).isNotEmpty();

      for (Path fixture : validFiles) {
        JsonNode event = MAPPER.readTree(Files.readString(fixture));
        List<Error> envelopeErrors = envelopeSchema.validate(event);
        assertThat(envelopeErrors).as("Envelope errors for %s", fixture.getFileName()).isEmpty();

        List<Error> payloadErrors = payloadSchema.validate(event.get("payload"));
        assertThat(payloadErrors).as("Payload errors for %s", fixture.getFileName()).isEmpty();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"TransferCompleted", "AccountOpened", "AccountStatusChanged"})
  void invalidFixturesFailPayloadValidation(String eventType) throws IOException {
    Schema payloadSchema = loadSchema(CONTRACTS_ROOT.resolve(eventType).resolve("v1.schema.json"));

    Path examplesDir = CONTRACTS_ROOT.resolve(eventType).resolve("examples");
    try (Stream<Path> files = Files.list(examplesDir)) {
      List<Path> invalidFiles =
          files.filter(p -> p.getFileName().toString().startsWith("invalid-")).toList();
      assertThat(invalidFiles).isNotEmpty();

      for (Path fixture : invalidFiles) {
        JsonNode event = MAPPER.readTree(Files.readString(fixture));
        List<Error> payloadErrors = payloadSchema.validate(event.get("payload"));
        assertThat(payloadErrors)
            .as("Expected validation errors for %s", fixture.getFileName())
            .isNotEmpty();
      }
    }
  }

  @Test
  void outboxProducerOutputMatchesTransferCompletedAndEnvelopeSchemas() throws IOException {
    AtomicReference<String> capturedJson = new AtomicReference<>();
    OutboxService outboxService =
        new OutboxService(
            new com.fincore.payments.outbox.application.OutboxEventStub() {
              @Override
              public void insertPending(
                  UUID eventId, String eventType, String payloadJson, Instant now) {
                capturedJson.set(payloadJson);
              }
            },
            MAPPER);

    outboxService.enqueueTransferCompleted(
        "corr-" + UUID.randomUUID(),
        new TransferCompletedPayload(
            UUID.randomUUID(),
            "TRANSFER",
            UUID.randomUUID(),
            "owner-sub",
            UUID.randomUUID(),
            "250.00",
            "PEN",
            Instant.parse("2026-12-01T15:04:05Z")));

    JsonNode produced = MAPPER.readTree(capturedJson.get());
    Schema envelopeSchema = loadSchema(CONTRACTS_ROOT.resolve("envelope.v1.schema.json"));
    Schema payloadSchema = loadSchema(CONTRACTS_ROOT.resolve("TransferCompleted/v1.schema.json"));

    assertThat(envelopeSchema.validate(produced)).isEmpty();
    assertThat(payloadSchema.validate(produced.get("payload"))).isEmpty();
  }

  @Test
  void envelopeSchemaRejectsUnknownProducer() throws IOException {
    Schema envelopeSchema = loadSchema(CONTRACTS_ROOT.resolve("envelope.v1.schema.json"));
    String badEnvelope =
        """
        {
          "eventId": "01938a3d-7f9c-7a3e-9f58-3a2f5b1c9e10",
          "eventType": "TransferCompleted",
          "eventVersion": 1,
          "occurredAt": "2026-12-01T15:04:05Z",
          "correlationId": "c3b1a2f0-7b1a-4c22-8f1b-9a0b1c2d3e4f",
          "producer": "unknown-service",
          "payload": {}
        }
        """;
    List<Error> errors = envelopeSchema.validate(MAPPER.readTree(badEnvelope));
    assertThat(errors).isNotEmpty();
  }

  private static Schema loadSchema(Path path) throws IOException {
    return REGISTRY.getSchema(Files.readString(path));
  }
}
