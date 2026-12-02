package com.fincore.payments.ledger.adapters.out.persistence;

import com.fincore.payments.ledger.application.LedgerRepository;
import com.fincore.payments.ledger.domain.EntryDirection;
import com.fincore.payments.ledger.domain.LedgerEntry;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcLedgerRepository implements LedgerRepository {

  private final JdbcClient jdbc;

  public JdbcLedgerRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void insertDoubleEntry(
      UUID transferId,
      UUID sourceAccountId,
      UUID destinationAccountId,
      BigDecimal amount,
      Instant createdAt) {
    Timestamp ts = Timestamp.from(createdAt);
    insertEntry(UUID.randomUUID(), transferId, sourceAccountId, EntryDirection.DEBIT, amount, ts);
    insertEntry(
        UUID.randomUUID(), transferId, destinationAccountId, EntryDirection.CREDIT, amount, ts);
  }

  private void insertEntry(
      UUID entryId,
      UUID transferId,
      UUID accountId,
      EntryDirection direction,
      BigDecimal amount,
      Timestamp createdAt) {
    jdbc.sql(
            """
            INSERT INTO payments.ledger_entries (
                id, transfer_id, account_id, direction, amount, created_at
            ) VALUES (:id, :transferId, :accountId, :direction, :amount, :createdAt)
            """)
        .param("id", entryId)
        .param("transferId", transferId)
        .param("accountId", accountId)
        .param("direction", direction.name())
        .param("amount", amount)
        .param("createdAt", createdAt)
        .update();
  }

  @Override
  public List<LedgerEntry> findByAccount(
      UUID accountId, Instant cursorCreatedAt, UUID cursorId, int limit) {
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT id, transfer_id, account_id, direction, amount, created_at
            FROM payments.ledger_entries
            WHERE account_id = :accountId
            """);
    if (cursorCreatedAt != null && cursorId != null) {
      sql.append(
          " AND (created_at < :cursorCreatedAt OR (created_at = :cursorCreatedAt AND id < :cursorId)) ");
    }
    sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit ");

    JdbcClient.StatementSpec spec =
        jdbc.sql(sql.toString()).param("accountId", accountId).param("limit", limit);
    if (cursorCreatedAt != null && cursorId != null) {
      spec =
          spec.param("cursorCreatedAt", Timestamp.from(cursorCreatedAt))
              .param("cursorId", cursorId);
    }
    return spec.query(this::mapRow).list();
  }

  private LedgerEntry mapRow(ResultSet rs, int rowNum) throws SQLException {
    return new LedgerEntry(
        rs.getObject("id", UUID.class),
        rs.getObject("transfer_id", UUID.class),
        rs.getObject("account_id", UUID.class),
        EntryDirection.valueOf(rs.getString("direction")),
        rs.getBigDecimal("amount"),
        rs.getTimestamp("created_at").toInstant());
  }
}
