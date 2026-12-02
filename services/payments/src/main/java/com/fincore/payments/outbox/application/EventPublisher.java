package com.fincore.payments.outbox.application;

import com.fincore.payments.outbox.domain.OutboxEvent;
import java.util.List;
import java.util.Set;

public interface EventPublisher {

  /** Publishes a batch of outbox events and returns the IDs of events that failed to publish. */
  Set<Long> publishBatch(List<OutboxEvent> batch);
}
