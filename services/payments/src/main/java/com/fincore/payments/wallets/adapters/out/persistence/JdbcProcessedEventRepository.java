package com.fincore.payments.wallets.adapters.out.persistence;

import com.fincore.payments.wallets.application.ProcessedEventRepository;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcProcessedEventRepository implements ProcessedEventRepository {

  private final JdbcClient jdbc;

  public JdbcProcessedEventRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean markIfAbsent(UUID eventId) {
    int rows =
        jdbc.sql(
                """
                INSERT INTO payments.processed_events (event_id, processed_at)
                VALUES (:eventId, NOW())
                ON CONFLICT (event_id) DO NOTHING
                """)
            .param("eventId", eventId)
            .update();
    return rows > 0;
  }
}
