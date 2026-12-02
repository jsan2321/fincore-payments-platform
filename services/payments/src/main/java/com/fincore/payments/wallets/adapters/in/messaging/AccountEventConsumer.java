package com.fincore.payments.wallets.adapters.in.messaging;

import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumes {@code AccountOpened} and {@code AccountStatusChanged} event envelopes (FR-PAY-001,
 * FR-PAY-002, FR-PAY-074; tested in MVP by TS-13, wired to SQS in Phase 4).
 */
@Component
public class AccountEventConsumer {

  private final AccountRegistryPort registryPort;
  private final ObjectMapper objectMapper;

  public AccountEventConsumer(AccountRegistryPort registryPort, ObjectMapper objectMapper) {
    this.registryPort = registryPort;
    this.objectMapper = objectMapper;
  }

  public void handleMessage(String rawJson) {
    JsonNode envelope = objectMapper.readTree(rawJson);
    UUID eventId = UUID.fromString(envelope.get("eventId").asText());
    String eventType = envelope.get("eventType").asText();
    String correlationId =
        envelope.hasNonNull("correlationId") ? envelope.get("correlationId").asText() : null;
    JsonNode payload = envelope.get("payload");

    String prevCorr = MDC.get("correlationId");
    MDC.put("eventId", eventId.toString());
    if (correlationId != null) {
      MDC.put("correlationId", correlationId);
    }
    try {
      switch (eventType) {
        case "AccountOpened" ->
            registryPort.applyAccountOpened(
                eventId,
                UUID.fromString(payload.get("accountId").asText()),
                payload.get("accountNumber").asText(),
                payload.get("ownerId").asText(),
                payload.get("currency").asText(),
                AccountStatus.valueOf(payload.get("status").asText()),
                payload.get("version").asLong());
        case "AccountStatusChanged" ->
            registryPort.applyAccountStatusChanged(
                eventId,
                UUID.fromString(payload.get("accountId").asText()),
                AccountStatus.valueOf(payload.get("newStatus").asText()),
                payload.get("version").asLong());
        default ->
            throw new IllegalArgumentException("Unsupported account eventType: " + eventType);
      }
    } finally {
      MDC.remove("eventId");
      if (prevCorr != null) {
        MDC.put("correlationId", prevCorr);
      } else {
        MDC.remove("correlationId");
      }
    }
  }
}
