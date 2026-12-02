package com.fincore.payments.outbox.adapters.out.persistence;

import com.fincore.payments.outbox.application.OutboxRepository;
import com.fincore.payments.outbox.domain.OutboxEvent;
import com.fincore.payments.outbox.domain.OutboxStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcOutboxRepository implements OutboxRepository {

  private final JdbcClient jdbc;

  public JdbcOutboxRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void insertPending(UUID eventId, String eventType, String payloadJson, Instant now) {
    Timestamp ts = Timestamp.from(now);
    jdbc.sql(
            """
            INSERT INTO payments.outbox_events (
                event_id, event_type, payload, status, attempts, next_attempt_at, created_at
            ) VALUES (
                :eventId, :eventType, CAST(:payload AS jsonb), 'PENDING', 0, :now, :now
            )
            """)
        .param("eventId", eventId)
        .param("eventType", eventType)
        .param("payload", payloadJson)
        .param("now", ts)
        .update();
  }

  @Override
  public List<OutboxEvent> claimPendingBatch(int batchSize) {
    return jdbc.sql(
            """
            SELECT id, event_id, event_type, payload::text AS payload,
                   status, attempts, next_attempt_at, created_at, published_at
            FROM payments.outbox_events
            WHERE status = 'PENDING' AND next_attempt_at <= NOW()
            ORDER BY created_at ASC, id ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """)
        .param("batchSize", batchSize)
        .query(this::mapRow)
        .list();
  }

  @Override
  public void markPublished(long id, Instant publishedAt) {
    jdbc.sql(
            """
            UPDATE payments.outbox_events
            SET status = 'PUBLISHED', published_at = :publishedAt
            WHERE id = :id
            """)
        .param("publishedAt", Timestamp.from(publishedAt))
        .param("id", id)
        .update();
  }

  @Override
  public void markForRetry(long id, int attempts, Instant nextAttemptAt) {
    jdbc.sql(
            """
            UPDATE payments.outbox_events
            SET attempts = :attempts, next_attempt_at = :nextAttemptAt
            WHERE id = :id
            """)
        .param("attempts", attempts)
        .param("nextAttemptAt", Timestamp.from(nextAttemptAt))
        .param("id", id)
        .update();
  }

  @Override
  public void markFailed(long id, int attempts) {
    jdbc.sql(
            """
            UPDATE payments.outbox_events
            SET status = 'FAILED', attempts = :attempts
            WHERE id = :id
            """)
        .param("attempts", attempts)
        .param("id", id)
        .update();
  }

  @Override
  public long countByStatus(String status) {
    Long count =
        jdbc.sql("SELECT COUNT(*) FROM payments.outbox_events WHERE status = :status")
            .param("status", status)
            .query(Long.class)
            .single();
    return count == null ? 0L : count;
  }

  @Override
  public double oldestPendingAgeSeconds() {
    Double age =
        jdbc.sql(
                """
                SELECT COALESCE(EXTRACT(EPOCH FROM (NOW() - MIN(created_at))), 0)
                FROM payments.outbox_events
                WHERE status = 'PENDING'
                """)
            .query(Double.class)
            .single();
    return age == null ? 0.0 : Math.max(0.0, age);
  }

  @Override
  public int purgePublishedOlderThanDays(int retentionDays) {
    Instant cutoff = Instant.now().minus(retentionDays, ChronoUnit.DAYS);
    return jdbc.sql(
            """
            DELETE FROM payments.outbox_events
            WHERE ctid IN (
                SELECT ctid FROM payments.outbox_events
                WHERE status = 'PUBLISHED' AND published_at < :cutoff
                LIMIT 1000
            )
            """)
        .param("cutoff", Timestamp.from(cutoff))
        .update();
  }

  private OutboxEvent mapRow(ResultSet rs, int rowNum) throws SQLException {
    Timestamp publishedTs = rs.getTimestamp("published_at");
    return new OutboxEvent(
        rs.getLong("id"),
        rs.getObject("event_id", UUID.class),
        rs.getString("event_type"),
        rs.getString("payload"),
        OutboxStatus.valueOf(rs.getString("status")),
        rs.getInt("attempts"),
        rs.getTimestamp("next_attempt_at").toInstant(),
        rs.getTimestamp("created_at").toInstant(),
        publishedTs == null ? null : publishedTs.toInstant());
  }
}
