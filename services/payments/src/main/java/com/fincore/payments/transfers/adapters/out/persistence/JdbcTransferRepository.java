package com.fincore.payments.transfers.adapters.out.persistence;

import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.transfers.application.TransferRepository;
import com.fincore.payments.transfers.domain.Transfer;
import com.fincore.payments.transfers.domain.TransferStatus;
import com.fincore.payments.transfers.domain.TransferType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTransferRepository implements TransferRepository {

  private final JdbcClient jdbc;

  public JdbcTransferRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void insert(Transfer transfer) {
    jdbc.sql(
            """
            INSERT INTO payments.transfers (
                id, type, source_account_id, destination_account_id, amount,
                currency, status, reference, caller, correlation_id, created_at
            ) VALUES (
                :id, :type, :sourceId, :destId, :amount,
                :currency, :status, :reference, :caller, :correlationId, :createdAt
            )
            """)
        .param("id", transfer.id())
        .param("type", transfer.type().name())
        .param("sourceId", transfer.sourceAccountId())
        .param("destId", transfer.destinationAccountId())
        .param("amount", transfer.amount())
        .param("currency", transfer.currency().name())
        .param("status", transfer.status().name())
        .param("reference", transfer.reference())
        .param("caller", transfer.caller())
        .param("correlationId", transfer.correlationId())
        .param("createdAt", Timestamp.from(transfer.createdAt()))
        .update();
  }

  @Override
  public Optional<Transfer> findById(UUID transferId) {
    return jdbc.sql(
            """
            SELECT id, type, source_account_id, destination_account_id, amount,
                   currency, status, reference, caller, correlation_id, created_at
            FROM payments.transfers
            WHERE id = :id
            """)
        .param("id", transferId)
        .query(this::mapRow)
        .optional();
  }

  @Override
  public List<Transfer> findFiltered(
      String callerOwnerFilter,
      UUID accountIdFilter,
      Instant from,
      Instant to,
      Instant cursorCreatedAt,
      UUID cursorId,
      int limit) {
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT DISTINCT t.id, t.type, t.source_account_id, t.destination_account_id,
                   t.amount, t.currency, t.status, t.reference, t.caller,
                   t.correlation_id, t.created_at
            FROM payments.transfers t
            JOIN payments.account_registry src ON src.account_id = t.source_account_id
            JOIN payments.account_registry dst ON dst.account_id = t.destination_account_id
            WHERE 1 = 1
            """);

    if (callerOwnerFilter != null) {
      sql.append(" AND (src.owner_id = :ownerId OR dst.owner_id = :ownerId) ");
    }
    if (accountIdFilter != null) {
      sql.append(
          " AND (t.source_account_id = :accountId OR t.destination_account_id = :accountId) ");
    }
    if (from != null) {
      sql.append(" AND t.created_at >= :fromTs ");
    }
    if (to != null) {
      sql.append(" AND t.created_at <= :toTs ");
    }
    if (cursorCreatedAt != null && cursorId != null) {
      sql.append(
          " AND (t.created_at < :cursorCreatedAt OR (t.created_at = :cursorCreatedAt AND t.id < :cursorId)) ");
    }
    sql.append(" ORDER BY t.created_at DESC, t.id DESC LIMIT :limit ");

    JdbcClient.StatementSpec spec = jdbc.sql(sql.toString()).param("limit", limit);
    if (callerOwnerFilter != null) {
      spec = spec.param("ownerId", callerOwnerFilter);
    }
    if (accountIdFilter != null) {
      spec = spec.param("accountId", accountIdFilter);
    }
    if (from != null) {
      spec = spec.param("fromTs", Timestamp.from(from));
    }
    if (to != null) {
      spec = spec.param("toTs", Timestamp.from(to));
    }
    if (cursorCreatedAt != null && cursorId != null) {
      spec =
          spec.param("cursorCreatedAt", Timestamp.from(cursorCreatedAt))
              .param("cursorId", cursorId);
    }
    return spec.query(this::mapRow).list();
  }

  private Transfer mapRow(ResultSet rs, int rowNum) throws SQLException {
    return new Transfer(
        rs.getObject("id", UUID.class),
        TransferType.valueOf(rs.getString("type")),
        rs.getObject("source_account_id", UUID.class),
        rs.getObject("destination_account_id", UUID.class),
        rs.getBigDecimal("amount"),
        Currency.valueOf(rs.getString("currency").trim()),
        TransferStatus.valueOf(rs.getString("status")),
        rs.getString("reference"),
        rs.getString("caller"),
        rs.getString("correlation_id"),
        rs.getTimestamp("created_at").toInstant());
  }
}
