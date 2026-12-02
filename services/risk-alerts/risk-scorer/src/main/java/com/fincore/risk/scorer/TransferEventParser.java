package com.fincore.risk.scorer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fincore.risk.domain.scoring.TransferSignal;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Validates incoming SQS event envelopes against canonical JSON Schemas. */
public final class TransferEventParser {

  private final ObjectMapper objectMapper;
  private final JsonSchema envelopeSchema;
  private final JsonSchema transferCompletedSchema;

  public TransferEventParser(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    SchemaValidatorsConfig config =
        SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build();
    this.envelopeSchema = loadSchema(factory, config, "/contracts/events/envelope.v1.schema.json");
    this.transferCompletedSchema =
        loadSchema(factory, config, "/contracts/events/TransferCompleted/v1.schema.json");
  }

  public TransferSignal parseAndValidate(String rawJson) {
    try {
      JsonNode root = objectMapper.readTree(rawJson);
      Set<ValidationMessage> envelopeErrors = envelopeSchema.validate(root);
      if (!envelopeErrors.isEmpty()) {
        throw new IllegalArgumentException("Envelope schema violation: " + envelopeErrors);
      }

      String eventType = root.get("eventType").asText();
      if (!"TransferCompleted".equals(eventType)) {
        throw new IllegalArgumentException("Unsupported eventType: " + eventType);
      }

      JsonNode payload = root.get("payload");
      Set<ValidationMessage> payloadErrors = transferCompletedSchema.validate(payload);
      if (!payloadErrors.isEmpty()) {
        throw new IllegalArgumentException("Payload schema violation: " + payloadErrors);
      }

      return new TransferSignal(
          UUID.fromString(root.get("eventId").asText()),
          UUID.fromString(payload.get("transferId").asText()),
          payload.get("transferType").asText(),
          UUID.fromString(payload.get("sourceAccountId").asText()),
          payload.get("sourceOwnerId").asText(),
          UUID.fromString(payload.get("destinationAccountId").asText()),
          new BigDecimal(payload.get("amount").asText()),
          payload.get("currency").asText(),
          Instant.parse(payload.get("completedAt").asText()),
          root.get("correlationId").asText());
    } catch (IOException ex) {
      throw new IllegalArgumentException("Malformed event JSON", ex);
    }
  }

  private static JsonSchema loadSchema(
      JsonSchemaFactory factory, SchemaValidatorsConfig config, String resourcePath) {
    try (InputStream is = TransferEventParser.class.getResourceAsStream(resourcePath)) {
      if (is == null) {
        throw new IllegalStateException("Missing schema resource: " + resourcePath);
      }
      String schemaJson = new String(is.readAllBytes(), StandardCharsets.UTF_8);
      return factory.getSchema(schemaJson, config);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to read schema resource: " + resourcePath, ex);
    }
  }
}
