package com.fincore.payments.outbox.application;

import com.fincore.payments.outbox.domain.TransferCompletedPayload;
import java.util.UUID;

public interface OutboxPort {

  UUID enqueueTransferCompleted(String correlationId, TransferCompletedPayload payload);
}
