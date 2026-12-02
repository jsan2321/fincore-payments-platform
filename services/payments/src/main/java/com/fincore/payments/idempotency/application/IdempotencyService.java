package com.fincore.payments.idempotency.application;

import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import com.fincore.payments.idempotency.domain.RequestFingerprint;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@Service
public class IdempotencyService implements IdempotencyPort {

  private final IdempotencyRepository repository;
  private final JsonMapper canonicalMapper;

  public IdempotencyService(IdempotencyRepository repository) {
    this.repository = repository;
    this.canonicalMapper =
        JsonMapper.builder().configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true).build();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<IdempotencyRecord> find(String caller, String idempotencyKey) {
    return repository.find(caller, idempotencyKey);
  }

  /** Reads committed idempotency record in a fresh transaction after a race conflict. */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public Optional<IdempotencyRecord> findCommitted(String caller, String idempotencyKey) {
    return repository.find(caller, idempotencyKey);
  }

  @Override
  public void insert(IdempotencyRecord record) {
    repository.insert(record);
  }

  @Override
  @Transactional
  public int purgeExpired(int retentionHours) {
    return repository.purgeOlderThanHours(retentionHours);
  }

  @Override
  public String canonicalFingerprint(String method, String path, Object canonicalPayload) {
    String json = canonicalMapper.writeValueAsString(canonicalPayload);
    return RequestFingerprint.sha256Hex(method, path, json);
  }
}
