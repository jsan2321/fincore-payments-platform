package com.fincore.payments.wallets.adapters.out.persistence;

import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.wallets.application.AccountRegistryRepository;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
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
public class JdbcAccountRegistryRepository implements AccountRegistryRepository {

  private final JdbcClient jdbc;

  public JdbcAccountRegistryRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean insertIfAbsent(
      UUID accountId,
      String accountNumber,
      String ownerId,
      String currency,
      AccountStatus status,
      long version) {
    int rows =
        jdbc.sql(
                """
                INSERT INTO payments.account_registry (
                    account_id, account_number, owner_id, currency, status, registry_version
                ) VALUES (:accountId, :accountNumber, :ownerId, :currency, :status, :version)
                ON CONFLICT (account_id) DO NOTHING
                """)
            .param("accountId", accountId)
            .param("accountNumber", accountNumber)
            .param("ownerId", ownerId)
            .param("currency", currency)
            .param("status", status.name())
            .param("version", version)
            .update();
    return rows > 0;
  }

  @Override
  public int updateStatusIfNewer(UUID accountId, AccountStatus newStatus, long version) {
    return jdbc.sql(
            """
            UPDATE payments.account_registry
            SET status = :status, registry_version = :version, updated_at = NOW()
            WHERE account_id = :accountId AND registry_version < :version
            """)
        .param("status", newStatus.name())
        .param("version", version)
        .param("accountId", accountId)
        .update();
  }

  @Override
  public int countByOwnerId(String ownerId) {
    Integer count =
        jdbc.sql("SELECT COUNT(*) FROM payments.account_registry WHERE owner_id = :ownerId")
            .param("ownerId", ownerId)
            .query(Integer.class)
            .single();
    return count == null ? 0 : count;
  }

  @Override
  public long nextAccountNumberSeq() {
    Long next =
        jdbc.sql("SELECT nextval('payments.account_number_seq')").query(Long.class).single();
    return next == null ? 100L : next;
  }

  @Override
  public Optional<AccountRegistryEntry> findById(UUID accountId) {
    return jdbc.sql(
            """
            SELECT account_id, account_number, owner_id, currency, status,
                   registry_version, created_at, updated_at
            FROM payments.account_registry
            WHERE account_id = :accountId
            """)
        .param("accountId", accountId)
        .query(this::mapRow)
        .optional();
  }

  @Override
  public Optional<AccountRegistryEntry> findByAccountNumber(String accountNumber) {
    return jdbc.sql(
            """
            SELECT account_id, account_number, owner_id, currency, status,
                   registry_version, created_at, updated_at
            FROM payments.account_registry
            WHERE account_number = :accountNumber
            """)
        .param("accountNumber", accountNumber)
        .query(this::mapRow)
        .optional();
  }

  @Override
  public List<AccountRegistryEntry> list(
      String ownerIdFilter, Instant cursorCreatedAt, UUID cursorId, int limit) {
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT account_id, account_number, owner_id, currency, status,
                   registry_version, created_at, updated_at
            FROM payments.account_registry
            WHERE owner_id <> 'SYSTEM'
            """);
    if (ownerIdFilter != null) {
      sql.append(" AND owner_id = :ownerId ");
    }
    if (cursorCreatedAt != null && cursorId != null) {
      sql.append(
          " AND (created_at < :cursorCreatedAt OR (created_at = :cursorCreatedAt AND account_id < :cursorId)) ");
    }
    sql.append(" ORDER BY created_at DESC, account_id DESC LIMIT :limit ");

    JdbcClient.StatementSpec spec = jdbc.sql(sql.toString()).param("limit", limit);
    if (ownerIdFilter != null) {
      spec = spec.param("ownerId", ownerIdFilter);
    }
    if (cursorCreatedAt != null && cursorId != null) {
      spec =
          spec.param("cursorCreatedAt", Timestamp.from(cursorCreatedAt))
              .param("cursorId", cursorId);
    }
    return spec.query(this::mapRow).list();
  }

  private AccountRegistryEntry mapRow(ResultSet rs, int rowNum) throws SQLException {
    return new AccountRegistryEntry(
        rs.getObject("account_id", UUID.class),
        rs.getString("account_number"),
        rs.getString("owner_id"),
        Currency.valueOf(rs.getString("currency").trim()),
        AccountStatus.valueOf(rs.getString("status")),
        rs.getLong("registry_version"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getTimestamp("updated_at").toInstant());
  }
}
