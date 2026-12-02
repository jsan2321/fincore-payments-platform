package com.fincore.payments.idempotency.application;

import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import java.util.Optional;

public interface IdempotencyPort {

  Optional<IdempotencyRecord> find(String caller, String idempotencyKey);

  void insert(IdempotencyRecord record);

  int purgeExpired(int retentionHours);

  String canonicalFingerprint(String method, String path, Object canonicalPayload);
}
