package com.fincore.payments.idempotency.application;

import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import java.util.Optional;

public interface IdempotencyRepository {

  Optional<IdempotencyRecord> find(String caller, String idempotencyKey);

  void insert(IdempotencyRecord record);

  int purgeOlderThanHours(int retentionHours);
}
