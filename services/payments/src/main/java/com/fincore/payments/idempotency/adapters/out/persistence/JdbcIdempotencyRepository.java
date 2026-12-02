package com.fincore.payments.idempotency.adapters.out.persistence;

import com.fincore.payments.idempotency.application.IdempotencyRepository;
import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcIdempotencyRepository implements IdempotencyRepository {

  private final JdbcClient jdbc;

  public JdbcIdempotencyRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<IdempotencyRecord> find(String caller, String idempotencyKey) {
    return jdbc.sql(
            """
            SELECT caller, idempotency_key, fingerprint, transfer_id,
                   response_status, response_body::text AS response_body, created_at
            FROM payments.idempotency_keys
            WHERE caller = :caller AND idempotency_key = :key
            """)
        .param("caller", caller)
        .param("key", idempotencyKey)
        .query(this::mapRow)
        .optional();
  }

  @Override
  public void insert(IdempotencyRecord record) {
    jdbc.sql(
            """
            INSERT INTO payments.idempotency_keys (
                caller, idempotency_key, fingerprint, transfer_id,
                response_status, response_body, created_at
            ) VALUES (
                :caller, :key, :fingerprint, :transferId,
                :responseStatus, CAST(:responseBody AS jsonb), :createdAt
            )
            """)
        .param("caller", record.caller())
        .param("key", record.idempotencyKey())
        .param("fingerprint", record.fingerprint())
        .param("transferId", record.transferId())
        .param("responseStatus", record.responseStatus())
        .param("responseBody", record.responseBody())
        .param("createdAt", Timestamp.from(record.createdAt()))
        .update();
  }

  @Override
  public int purgeOlderThanHours(int retentionHours) {
    Instant cutoff = Instant.now().minus(retentionHours, ChronoUnit.HOURS);
    return jdbc.sql(
            """
            DELETE FROM payments.idempotency_keys
            WHERE ctid IN (
                SELECT ctid FROM payments.idempotency_keys
                WHERE created_at < :cutoff
                LIMIT 1000
            )
            """)
        .param("cutoff", Timestamp.from(cutoff))
        .update();
  }

  private IdempotencyRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
    return new IdempotencyRecord(
        rs.getString("caller"),
        rs.getString("idempotency_key"),
        rs.getString("fingerprint"),
        rs.getObject("transfer_id", UUID.class),
        rs.getInt("response_status"),
        rs.getString("response_body"),
        rs.getTimestamp("created_at").toInstant());
  }
}
