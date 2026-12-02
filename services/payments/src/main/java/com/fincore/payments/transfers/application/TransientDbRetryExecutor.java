package com.fincore.payments.transfers.application;

import com.fincore.payments.config.PaymentsProperties;
import java.sql.SQLException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * Bounded retry wrapper for transient PostgreSQL deadlock ({@code 40P01}) and serialization ({@code
 * 40001}) failures (FR-PAY-042). Must execute outside {@code @Transactional}.
 */
@Component
public class TransientDbRetryExecutor {

  private static final Logger log = LoggerFactory.getLogger(TransientDbRetryExecutor.class);

  private final int maxAttempts;

  public TransientDbRetryExecutor(PaymentsProperties properties) {
    this.maxAttempts = Math.max(1, properties.txRetry().maxAttempts());
  }

  public <T> T executeWithRetry(Supplier<T> action) {
    int attempts = 0;
    while (true) {
      attempts++;
      try {
        return action.get();
      } catch (DataAccessException ex) {
        String sqlState = extractSqlState(ex);
        boolean transientError = "40P01".equals(sqlState) || "40001".equals(sqlState);
        if (!transientError || attempts >= maxAttempts) {
          throw ex;
        }
        log.warn("Transient PostgreSQL error sqlState={} attempt={}; retrying", sqlState, attempts);
        sleepBackoff(25L * attempts);
      }
    }
  }

  private static String extractSqlState(Throwable throwable) {
    Throwable cur = throwable;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        return sqlEx.getSQLState();
      }
      cur = cur.getCause();
    }
    return null;
  }

  private static void sleepBackoff(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
