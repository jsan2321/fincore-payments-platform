package com.fincore.payments.outbox.application;

import com.fincore.payments.outbox.domain.EventEnvelope;
import com.fincore.payments.outbox.domain.TransferCompletedPayload;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class OutboxService {

  public static final String PRODUCER = "payments-service";

  private final OutboxRepository outboxRepository;
  private final ObjectMapper objectMapper;

  public OutboxService(OutboxRepository outboxRepository, ObjectMapper objectMapper) {
    this.outboxRepository = outboxRepository;
    this.objectMapper = objectMapper;
  }

  public UUID enqueueTransferCompleted(String correlationId, TransferCompletedPayload payload) {
    UUID eventId = UUID.randomUUID();
    Instant now = payload.completedAt();
    String effectiveCorr =
        (correlationId == null || correlationId.isBlank())
            ? UUID.randomUUID().toString()
            : correlationId;

    EventEnvelope<TransferCompletedPayload> envelope =
        new EventEnvelope<>(eventId, "TransferCompleted", 1, now, effectiveCorr, PRODUCER, payload);
    String json = objectMapper.writeValueAsString(envelope);
    outboxRepository.insertPending(eventId, "TransferCompleted", json, now);
    return eventId;
  }
}
