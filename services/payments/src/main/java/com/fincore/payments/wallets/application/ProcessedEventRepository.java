package com.fincore.payments.wallets.application;

import java.util.UUID;

public interface ProcessedEventRepository {

  /** Inserts {@code eventId} if absent; returns {@code true} if newly inserted. */
  boolean markIfAbsent(UUID eventId);
}
