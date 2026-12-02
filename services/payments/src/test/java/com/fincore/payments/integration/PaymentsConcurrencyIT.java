package com.fincore.payments.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fincore.payments.transfers.application.TransientDbRetryExecutor;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PaymentsConcurrencyIT extends AbstractPostgresIntegrationTest {

  private final HttpClient http = HttpClient.newHttpClient();

  @Autowired private JdbcClient jdbc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TransientDbRetryExecutor retryExecutor;

  @AfterEach
  void verifyReconciliation() {
    LedgerReconciliationAssertions.assertZeroDiscrepancies(jdbc);
  }

  @Test
  @Tag("TS-02")
  @Tag("TS-17")
  @Tag("D2")
  @DisplayName(
      "TS-02: 10 parallel transfers of 30.00 from balance 100.00 -> exactly 3 succeed, balance 10.00")
  void parallelWithdrawalsNeverOverdraw() throws Exception {
    String aliceJwt = mintToken("alice-conc-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-conc-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-conc-" + UUID.randomUUID(), "ADMIN");

    AccountInfo alice = openAccountHttp(aliceJwt);
    AccountInfo bob = openAccountHttp(bobJwt);
    depositHttp(adminJwt, alice.accountNumber(), "100.00");

    int threads = 10;
    List<HttpResponse<String>> responses =
        runConcurrently(
            threads,
            i ->
                postTransferHttp(
                    aliceJwt,
                    "ts02-key-" + i + "-" + UUID.randomUUID(),
                    alice.accountId(),
                    bob.accountNumber(),
                    "30.00"));

    long succeeded = responses.stream().filter(r -> r.statusCode() == 201).count();
    long rejected = responses.stream().filter(r -> r.statusCode() == 422).count();
    assertThat(succeeded).isEqualTo(3);
    assertThat(rejected).isEqualTo(7);

    BigDecimal aliceBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", alice.accountId())
            .query(BigDecimal.class)
            .single();
    BigDecimal bobBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", bob.accountId())
            .query(BigDecimal.class)
            .single();
    assertThat(aliceBalance).isEqualByComparingTo("10.00");
    assertThat(bobBalance).isEqualByComparingTo("90.00");

    Integer txCount =
        jdbc.sql("SELECT COUNT(*) FROM payments.transfers WHERE source_account_id = :id")
            .param("id", alice.accountId())
            .query(Integer.class)
            .single();
    assertThat(txCount).isEqualTo(3);
  }

  @Test
  @Tag("TS-03")
  @Tag("TS-17")
  @DisplayName("TS-03: Opposite-direction concurrent transfers A<->B complete without deadlock")
  void oppositeDirectionConcurrentTransfersNeverDeadlock() throws Exception {
    String aliceJwt = mintToken("alice-dl-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-dl-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-dl-" + UUID.randomUUID(), "ADMIN");

    AccountInfo alice = openAccountHttp(aliceJwt);
    AccountInfo bob = openAccountHttp(bobJwt);
    depositHttp(adminJwt, alice.accountNumber(), "1000.00");
    depositHttp(adminJwt, bob.accountNumber(), "1000.00");

    int totalThreads = 20;
    List<HttpResponse<String>> responses =
        runConcurrently(
            totalThreads,
            i -> {
              if (i % 2 == 0) {
                return postTransferHttp(
                    aliceJwt,
                    "ab-" + i + "-" + UUID.randomUUID(),
                    alice.accountId(),
                    bob.accountNumber(),
                    "10.00");
              }
              return postTransferHttp(
                  bobJwt,
                  "ba-" + i + "-" + UUID.randomUUID(),
                  bob.accountId(),
                  alice.accountNumber(),
                  "10.00");
            });

    assertThat(responses).allMatch(r -> r.statusCode() == 201);

    BigDecimal aliceBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", alice.accountId())
            .query(BigDecimal.class)
            .single();
    BigDecimal bobBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", bob.accountId())
            .query(BigDecimal.class)
            .single();
    assertThat(aliceBalance).isEqualByComparingTo("1000.00");
    assertThat(bobBalance).isEqualByComparingTo("1000.00");
  }

  @Test
  @Tag("TS-04")
  @Tag("TS-17")
  @Tag("D4")
  @DisplayName(
      "TS-04: 10 simultaneous requests with identical Idempotency-Key create exactly 1 transfer")
  void concurrentIdempotentRequestsCreateOneTransfer() throws Exception {
    String aliceJwt = mintToken("alice-idem-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-idem-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-idem-" + UUID.randomUUID(), "ADMIN");

    AccountInfo alice = openAccountHttp(aliceJwt);
    AccountInfo bob = openAccountHttp(bobJwt);
    depositHttp(adminJwt, alice.accountNumber(), "500.00");

    String sharedKey = "same-key-" + UUID.randomUUID();
    List<HttpResponse<String>> responses =
        runConcurrently(
            10,
            i ->
                postTransferHttp(
                    aliceJwt, sharedKey, alice.accountId(), bob.accountNumber(), "75.00"));

    Set<String> transferIds = new HashSet<>();
    for (HttpResponse<String> r : responses) {
      assertThat(r.statusCode()).isIn(201, 409);
      if (r.statusCode() == 201) {
        transferIds.add(objectMapper.readTree(r.body()).get("transferId").asText());
      } else {
        assertThat(objectMapper.readTree(r.body()).get("code").asText())
            .isEqualTo("IDEMPOTENCY_IN_PROGRESS");
      }
    }
    assertThat(transferIds).hasSize(1);

    Integer txCount =
        jdbc.sql("SELECT COUNT(*) FROM payments.transfers WHERE source_account_id = :id")
            .param("id", alice.accountId())
            .query(Integer.class)
            .single();
    assertThat(txCount).isEqualTo(1);

    BigDecimal aliceBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", alice.accountId())
            .query(BigDecimal.class)
            .single();
    assertThat(aliceBalance).isEqualByComparingTo("425.00");
  }

  @Test
  @DisplayName("FR-PAY-042: Bounded transient DB retry recovers from deadlock 40P01")
  void transientDeadlockRetrySucceedsWithinBound() {
    AtomicInteger calls = new AtomicInteger(0);
    String result =
        retryExecutor.executeWithRetry(
            () -> {
              if (calls.incrementAndGet() < 3) {
                throw new CannotAcquireLockException(
                    "deadlock", new SQLException("deadlock detected", "40P01"));
              }
              return "committed";
            });
    assertThat(result).isEqualTo("committed");
    assertThat(calls.get()).isEqualTo(3);
  }

  private List<HttpResponse<String>> runConcurrently(
      int threads, ThrowingIntFunction<HttpResponse<String>> task) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<HttpResponse<String>>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < threads; i++) {
        final int idx = i;
        futures.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  start.await();
                  return task.apply(idx);
                }));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      start.countDown();
      List<HttpResponse<String>> results = new ArrayList<>(threads);
      for (Future<HttpResponse<String>> f : futures) {
        results.add(f.get(30, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  private AccountInfo openAccountHttp(String jwt) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/accounts"))
            .header("Authorization", "Bearer " + jwt)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    assertThat(res.statusCode()).isEqualTo(201);
    JsonNode json = objectMapper.readTree(res.body());
    return new AccountInfo(
        UUID.fromString(json.get("accountId").asText()), json.get("accountNumber").asText());
  }

  private void depositHttp(String adminJwt, String destNumber, String amount) throws Exception {
    String body =
        """
        {"destinationAccountNumber":"%s","amount":"%s","currency":"PEN"}
        """
            .formatted(destNumber, amount);
    HttpRequest req =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/deposits"))
            .header("Authorization", "Bearer " + adminJwt)
            .header("Idempotency-Key", "dep-" + UUID.randomUUID())
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    assertThat(res.statusCode()).isEqualTo(201);
  }

  private HttpResponse<String> postTransferHttp(
      String jwt, String key, UUID sourceId, String destNumber, String amount) throws Exception {
    String body =
        """
        {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"%s","currency":"PEN"}
        """
            .formatted(sourceId, destNumber, amount);
    HttpRequest req =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/transfers"))
            .header("Authorization", "Bearer " + jwt)
            .header("Idempotency-Key", key)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    return http.send(req, HttpResponse.BodyHandlers.ofString());
  }

  @FunctionalInterface
  private interface ThrowingIntFunction<R> {
    R apply(int index) throws Exception;
  }

  private record AccountInfo(UUID accountId, String accountNumber) {}
}
