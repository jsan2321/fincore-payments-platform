package com.fincore.risk.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Consumer contract validation for TransferCompleted v1 events (FR-CI-005, TS-18). */
@Tag("TS-18")
class TransferCompletedContractTest {

  private static final Path CONTRACTS_ROOT = Path.of("../../../contracts/events");
  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final JsonSchemaFactory FACTORY =
      JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
  private static final SchemaValidatorsConfig CONFIG =
      SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();

  @Test
  void validTransferCompletedFixturesPassSchemaValidation() throws IOException {
    JsonSchema envelopeSchema = loadSchema(CONTRACTS_ROOT.resolve("envelope.v1.schema.json"));
    JsonSchema payloadSchema =
        loadSchema(CONTRACTS_ROOT.resolve("TransferCompleted/v1.schema.json"));

    Path examplesDir = CONTRACTS_ROOT.resolve("TransferCompleted/examples");
    try (Stream<Path> files = Files.list(examplesDir)) {
      List<Path> validFiles =
          files.filter(p -> p.getFileName().toString().startsWith("valid-")).toList();
      assertThat(validFiles).isNotEmpty();

      for (Path fixture : validFiles) {
        JsonNode event = MAPPER.readTree(Files.readString(fixture));
        Set<ValidationMessage> envelopeErrors = envelopeSchema.validate(event);
        assertThat(envelopeErrors).as("Envelope errors for %s", fixture.getFileName()).isEmpty();

        Set<ValidationMessage> payloadErrors = payloadSchema.validate(event.get("payload"));
        assertThat(payloadErrors).as("Payload errors for %s", fixture.getFileName()).isEmpty();
      }
    }
  }

  @Test
  void invalidTransferCompletedFixturesFailSchemaValidation() throws IOException {
    JsonSchema payloadSchema =
        loadSchema(CONTRACTS_ROOT.resolve("TransferCompleted/v1.schema.json"));

    Path examplesDir = CONTRACTS_ROOT.resolve("TransferCompleted/examples");
    try (Stream<Path> files = Files.list(examplesDir)) {
      List<Path> invalidFiles =
          files.filter(p -> p.getFileName().toString().startsWith("invalid-")).toList();
      assertThat(invalidFiles).isNotEmpty();

      for (Path fixture : invalidFiles) {
        JsonNode event = MAPPER.readTree(Files.readString(fixture));
        Set<ValidationMessage> payloadErrors = payloadSchema.validate(event.get("payload"));
        assertThat(payloadErrors)
            .as("Expected validation errors for %s", fixture.getFileName())
            .isNotEmpty();
      }
    }
  }

  private static JsonSchema loadSchema(Path path) throws IOException {
    return FACTORY.getSchema(Files.readString(path), CONFIG);
  }
}
