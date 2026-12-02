package com.fincore.payments.wallets.adapters.out.persistence;

import com.fincore.payments.wallets.application.LockedWallet;
import com.fincore.payments.wallets.application.WalletRepository;
import com.fincore.payments.wallets.domain.AccountStatus;
import com.fincore.payments.wallets.domain.Wallet;
import com.fincore.payments.wallets.domain.WalletType;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWalletRepository implements WalletRepository {

  private final JdbcClient jdbc;

  public JdbcWalletRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void createCustomerWalletIfAbsent(UUID accountId) {
    jdbc.sql(
            """
            INSERT INTO payments.wallets (account_id, balance, type, updated_at)
            VALUES (:accountId, 0.0000, 'CUSTOMER', NOW())
            ON CONFLICT (account_id) DO NOTHING
            """)
        .param("accountId", accountId)
        .update();
  }

  @Override
  public Optional<Wallet> findById(UUID accountId) {
    return jdbc.sql(
            """
            SELECT account_id, balance, type, updated_at
            FROM payments.wallets
            WHERE account_id = :accountId
            """)
        .param("accountId", accountId)
        .query(this::mapWallet)
        .optional();
  }

  @Override
  public List<LockedWallet> lockWalletsOrdered(UUID firstAccountId, UUID secondAccountId) {
    return jdbc.sql(
            """
            SELECT w.account_id, r.account_number, r.owner_id, r.status, w.type, w.balance
            FROM payments.wallets w
            JOIN payments.account_registry r ON r.account_id = w.account_id
            WHERE w.account_id IN (:firstId, :secondId)
            ORDER BY w.account_id ASC
            FOR UPDATE
            """)
        .param("firstId", firstAccountId)
        .param("secondId", secondAccountId)
        .query(this::mapLockedWallet)
        .list();
  }

  @Override
  public void adjustBalance(UUID accountId, BigDecimal delta) {
    jdbc.sql(
            """
            UPDATE payments.wallets
            SET balance = balance + :delta, updated_at = NOW()
            WHERE account_id = :accountId
            """)
        .param("delta", delta)
        .param("accountId", accountId)
        .update();
  }

  private Wallet mapWallet(ResultSet rs, int rowNum) throws SQLException {
    return new Wallet(
        rs.getObject("account_id", UUID.class),
        rs.getBigDecimal("balance"),
        WalletType.valueOf(rs.getString("type")),
        rs.getTimestamp("updated_at").toInstant());
  }

  private LockedWallet mapLockedWallet(ResultSet rs, int rowNum) throws SQLException {
    return new LockedWallet(
        rs.getObject("account_id", UUID.class),
        rs.getString("account_number"),
        rs.getString("owner_id"),
        AccountStatus.valueOf(rs.getString("status")),
        WalletType.valueOf(rs.getString("type")),
        rs.getBigDecimal("balance"));
  }
}
