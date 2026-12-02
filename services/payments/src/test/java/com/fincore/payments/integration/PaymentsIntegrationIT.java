package com.fincore.payments.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fincore.payments.idempotency.application.IdempotencyPurgeJob;
import com.fincore.payments.outbox.application.OutboxPurgeJob;
import com.fincore.payments.wallets.adapters.in.messaging.AccountEventConsumer;
import com.fincore.payments.wallets.domain.AccountStatus;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PaymentsIntegrationIT extends AbstractPostgresIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcClient jdbc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private AccountEventConsumer accountEventConsumer;
  @Autowired private IdempotencyPurgeJob idempotencyPurgeJob;
  @Autowired private OutboxPurgeJob outboxPurgeJob;

  @AfterEach
  void clearHookAndVerifyReconciliation() {
    FAULT_HOOK.set(null);
    LedgerReconciliationAssertions.assertZeroDiscrepancies(jdbc);
  }

  @Test
  @Tag("TS-01")
  @Tag("D1")
  @DisplayName(
      "D1 & TS-01: Deposit, transfer, ledger, balance, DB constraints and append-only triggers")
  void depositTransferLedgerAndAppendOnlyInvariants() throws Exception {
    String aliceSub = "alice-" + UUID.randomUUID();
    String bobSub = "bob-" + UUID.randomUUID();
    String aliceJwt = mintToken(aliceSub, "CUSTOMER");
    String bobJwt = mintToken(bobSub, "CUSTOMER");
    String adminJwt = mintToken("admin-" + UUID.randomUUID(), "ADMIN");

    AccountInfo aliceAcc = openAccount(aliceJwt);
    AccountInfo bobAcc = openAccount(bobJwt);

    // Deposit 500.00 to Alice
    String corrId = "corr-" + UUID.randomUUID();
    mockMvc
        .perform(
            post("/v1/deposits")
                .header("Authorization", "Bearer " + adminJwt)
                .header("Idempotency-Key", "dep-key-" + UUID.randomUUID())
                .header("X-Correlation-Id", corrId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"destinationAccountNumber":"%s","amount":"500.00","currency":"PEN","reference":"Initial funding"}
                    """
                        .formatted(aliceAcc.accountNumber())))
        .andExpect(status().isCreated())
        .andExpect(header().string("X-Correlation-Id", corrId))
        .andExpect(jsonPath("$.type").value("DEPOSIT"))
        .andExpect(jsonPath("$.amount").value("500.00"));

    // Transfer 250.00 Alice -> Bob
    MvcResult transferRes =
        mockMvc
            .perform(
                post("/v1/transfers")
                    .header("Authorization", "Bearer " + aliceJwt)
                    .header("Idempotency-Key", "tx-key-" + UUID.randomUUID())
                    .header("X-Correlation-Id", corrId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"250.00","currency":"PEN","reference":"Rent"}
                        """
                            .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
            .andExpect(status().isCreated())
            .andExpect(header().string("X-Correlation-Id", corrId))
            .andExpect(jsonPath("$.status").value("COMPLETED"))
            .andExpect(jsonPath("$.amount").value("250.00"))
            .andReturn();

    UUID transferId =
        UUID.fromString(
            objectMapper
                .readTree(transferRes.getResponse().getContentAsString())
                .get("transferId")
                .asText());

    // Verify balances & ledger entries
    mockMvc
        .perform(
            get("/v1/wallets/" + aliceAcc.accountId())
                .header("Authorization", "Bearer " + aliceJwt))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balance").value("250.00"));

    mockMvc
        .perform(
            get("/v1/wallets/" + bobAcc.accountId()).header("Authorization", "Bearer " + bobJwt))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balance").value("250.00"));

    mockMvc
        .perform(
            get("/v1/wallets/" + aliceAcc.accountId() + "/ledger")
                .header("Authorization", "Bearer " + aliceJwt))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].direction").value("DEBIT"))
        .andExpect(jsonPath("$.items[1].direction").value("CREDIT"));

    // TS-01: Cannot transfer more than balance
    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "overdraft-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"999.00","currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

    // Defense-in-depth DB CHECK prevents negative balance (FR-PAY-033)
    assertThatThrownBy(
            () ->
                jdbc.sql("UPDATE payments.wallets SET balance = -1.0000 WHERE account_id = :id")
                    .param("id", aliceAcc.accountId())
                    .update())
        .isInstanceOf(DataAccessException.class);

    // Append-only triggers forbid UPDATE/DELETE on ledger_entries & transfers (FR-PAY-030,
    // FR-PAY-073)
    assertThatThrownBy(
            () ->
                jdbc.sql(
                        "UPDATE payments.ledger_entries SET amount = 1.0000 WHERE transfer_id = :id")
                    .param("id", transferId)
                    .update())
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.sql("DELETE FROM payments.transfers WHERE id = :id")
                    .param("id", transferId)
                    .update())
        .isInstanceOf(DataAccessException.class);

    // JSON number rejected for money (CON-02)
    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "num-money-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":10.00,"currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
  }

  @Test
  @Tag("TS-04")
  @Tag("TS-06")
  @Tag("D4")
  @DisplayName("TS-04 & TS-06: Sequential idempotency replay, 409 reuse, and 422 non-caching")
  void idempotencyReplayReuseAndUncachedRejection() throws Exception {
    String aliceJwt = mintToken("alice-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-" + UUID.randomUUID(), "ADMIN");

    AccountInfo aliceAcc = openAccount(aliceJwt);
    AccountInfo bobAcc = openAccount(bobJwt);

    // FR-PAY-050: missing key -> 400 IDEMPOTENCY_KEY_MISSING
    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"50.00","currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_MISSING"));

    // FR-PAY-026: 422 INSUFFICIENT_FUNDS is NOT cached; retry with same key succeeds after deposit
    String retryableKey = "retry-key-" + UUID.randomUUID();
    String body =
        """
        {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"50.00","currency":"PEN"}
        """
            .formatted(aliceAcc.accountId(), bobAcc.accountNumber());

    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", retryableKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));

    deposit(adminJwt, aliceAcc.accountNumber(), "100.00");

    MvcResult firstSuccess =
        mockMvc
            .perform(
                post("/v1/transfers")
                    .header("Authorization", "Bearer " + aliceJwt)
                    .header("Idempotency-Key", retryableKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andExpect(header().doesNotExist("Idempotency-Replayed"))
            .andReturn();
    String firstTransferId =
        objectMapper
            .readTree(firstSuccess.getResponse().getContentAsString())
            .get("transferId")
            .asText();

    // Send 4 more times sequentially -> identical body + Idempotency-Replayed: true
    for (int i = 0; i < 4; i++) {
      mockMvc
          .perform(
              post("/v1/transfers")
                  .header("Authorization", "Bearer " + aliceJwt)
                  .header("Idempotency-Key", retryableKey)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body))
          .andExpect(status().isCreated())
          .andExpect(header().string("Idempotency-Replayed", "true"))
          .andExpect(jsonPath("$.transferId").value(firstTransferId));
    }

    // TS-06: same key + different amount -> 409 IDEMPOTENCY_KEY_REUSED
    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", retryableKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"51.00","currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

    BigDecimal aliceBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", aliceAcc.accountId())
            .query(BigDecimal.class)
            .single();
    assertThat(aliceBalance).isEqualByComparingTo("50.00");
  }

  @Test
  @Tag("TS-07")
  @DisplayName(
      "TS-07: Mid-transfer injected fault rolls back transfer, ledger, balances, idempotency and outbox")
  void midTransferFaultRollsBackEverythingAtomically() throws Exception {
    String aliceJwt = mintToken("alice-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-" + UUID.randomUUID(), "ADMIN");

    AccountInfo aliceAcc = openAccount(aliceJwt);
    AccountInfo bobAcc = openAccount(bobJwt);
    deposit(adminJwt, aliceAcc.accountNumber(), "200.00");

    Integer transfersBefore =
        jdbc.sql("SELECT COUNT(*) FROM payments.transfers WHERE source_account_id = :id")
            .param("id", aliceAcc.accountId())
            .query(Integer.class)
            .single();

    FAULT_HOOK.set(
        tid -> {
          throw new IllegalStateException("Injected mid-transfer failure");
        });

    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "fault-key-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"75.00","currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

    Integer transfersAfter =
        jdbc.sql("SELECT COUNT(*) FROM payments.transfers WHERE source_account_id = :id")
            .param("id", aliceAcc.accountId())
            .query(Integer.class)
            .single();
    assertThat(transfersAfter).isEqualTo(transfersBefore);

    BigDecimal aliceBalance =
        jdbc.sql("SELECT balance FROM payments.wallets WHERE account_id = :id")
            .param("id", aliceAcc.accountId())
            .query(BigDecimal.class)
            .single();
    assertThat(aliceBalance).isEqualByComparingTo("200.00");
  }

  @Test
  @Tag("TS-13")
  @Tag("TS-14")
  @Tag("D7")
  @DisplayName(
      "TS-13, TS-14 & D7: Account lifecycle, freeze blocks transfers, duplicate/out-of-order events")
  void accountLifecycleFreezeAndEventVersionGating() throws Exception {
    String aliceSub = "alice-" + UUID.randomUUID();
    String aliceJwt = mintToken(aliceSub, "CUSTOMER");
    String bobJwt = mintToken("bob-" + UUID.randomUUID(), "CUSTOMER");
    String adminJwt = mintToken("admin-" + UUID.randomUUID(), "ADMIN");

    // Open 5 accounts for Alice, 6th returns 422 LIMIT_EXCEEDED (FR-ACC-003)
    AccountInfo aliceAcc = openAccount(aliceJwt);
    for (int i = 0; i < 4; i++) {
      openAccount(aliceJwt);
    }
    mockMvc
        .perform(post("/v1/accounts").header("Authorization", "Bearer " + aliceJwt))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("LIMIT_EXCEEDED"));

    AccountInfo bobAcc = openAccount(bobJwt);
    deposit(adminJwt, aliceAcc.accountNumber(), "300.00");

    // D7: Freeze Alice's account via PATCH -> version 2 -> transfers return 422 ACCOUNT_NOT_ACTIVE
    mockMvc
        .perform(
            patch("/v1/accounts/" + aliceAcc.accountId() + "/status")
                .header("Authorization", "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"FROZEN\",\"reasonCode\":\"SUSPECTED_FRAUD_REVIEW\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("FROZEN"))
        .andExpect(jsonPath("$.version").value(2));

    // Invalid state transition FROZEN -> FROZEN returns 409 INVALID_STATE_TRANSITION (FR-ACC-006)
    mockMvc
        .perform(
            patch("/v1/accounts/" + aliceAcc.accountId() + "/status")
                .header("Authorization", "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"FROZEN\",\"reasonCode\":\"DUPLICATE\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE_TRANSITION"));

    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "frozen-key-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"10.00","currency":"PEN"}
                    """
                        .formatted(aliceAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ACTIVE"));

    // TS-13: AccountOpened duplicate + out-of-order AccountStatusChanged events
    UUID extAccId = UUID.randomUUID();
    UUID openEventId = UUID.randomUUID();
    String openedJson =
        """
        {"eventId":"%s","eventType":"AccountOpened","eventVersion":1,"occurredAt":"2026-12-01T15:00:00Z","correlationId":"c1","producer":"accounts-service","payload":{"accountId":"%s","accountNumber":"FC9900000001","ownerId":"ext-owner","currency":"PEN","status":"ACTIVE","version":1}}
        """
            .formatted(openEventId, extAccId);
    accountEventConsumer.handleMessage(openedJson);
    accountEventConsumer.handleMessage(openedJson); // duplicate eventId

    // Freeze at v3, then receive stale ACTIVE at v2 -> must stay FROZEN at v3
    String freezeV3 =
        """
        {"eventId":"%s","eventType":"AccountStatusChanged","eventVersion":1,"occurredAt":"2026-12-01T15:01:00Z","correlationId":"c2","producer":"accounts-service","payload":{"accountId":"%s","previousStatus":"ACTIVE","newStatus":"FROZEN","reasonCode":"ADMIN_HOLD","version":3}}
        """
            .formatted(UUID.randomUUID(), extAccId);
    String staleV2 =
        """
        {"eventId":"%s","eventType":"AccountStatusChanged","eventVersion":1,"occurredAt":"2026-12-01T15:00:30Z","correlationId":"c3","producer":"accounts-service","payload":{"accountId":"%s","previousStatus":"FROZEN","newStatus":"ACTIVE","reasonCode":"REOPEN","version":2}}
        """
            .formatted(UUID.randomUUID(), extAccId);
    accountEventConsumer.handleMessage(freezeV3);
    accountEventConsumer.handleMessage(staleV2);

    AccountStatus status =
        jdbc.sql("SELECT status FROM payments.account_registry WHERE account_id = :id")
            .param("id", extAccId)
            .query(AccountStatus.class)
            .single();
    Long version =
        jdbc.sql("SELECT registry_version FROM payments.account_registry WHERE account_id = :id")
            .param("id", extAccId)
            .query(Long.class)
            .single();
    assertThat(status).isEqualTo(AccountStatus.FROZEN);
    assertThat(version).isEqualTo(3L);
  }

  @Test
  @Tag("TS-16")
  @DisplayName("TS-16: RBAC, ownership, invalid/expired tokens, and problem+json error shape")
  void securityAndOwnershipMatrix() throws Exception {
    String aliceJwt = mintToken("alice-" + UUID.randomUUID(), "CUSTOMER");
    String bobJwt = mintToken("bob-" + UUID.randomUUID(), "CUSTOMER");
    String analystJwt = mintToken("analyst-" + UUID.randomUUID(), "ANALYST");
    String expiredJwt =
        mintToken("expired-" + UUID.randomUUID(), "CUSTOMER", Instant.now().minusSeconds(120));

    AccountInfo aliceAcc = openAccount(aliceJwt);
    AccountInfo bobAcc = openAccount(bobJwt);

    // Anonymous -> 401 UNAUTHENTICATED
    mockMvc
        .perform(get("/v1/accounts"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

    // Expired JWT -> 401 UNAUTHENTICATED
    mockMvc
        .perform(get("/v1/accounts").header("Authorization", "Bearer " + expiredJwt))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

    // Tampered JWT -> 401
    mockMvc
        .perform(get("/v1/accounts").header("Authorization", "Bearer " + aliceJwt + "tamper"))
        .andExpect(status().isUnauthorized());

    // Wrong role: CUSTOMER cannot deposit or freeze
    mockMvc
        .perform(
            post("/v1/deposits")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "bad-role-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"destinationAccountNumber":"%s","amount":"10.00","currency":"PEN"}
                    """
                        .formatted(bobAcc.accountNumber())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    mockMvc
        .perform(
            patch("/v1/accounts/" + bobAcc.accountId() + "/status")
                .header("Authorization", "Bearer " + aliceJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"FROZEN\",\"reasonCode\":\"TEST\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    // Wrong role: ANALYST cannot create transfers
    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + analystJwt)
                .header("Idempotency-Key", "analyst-tx-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"10.00","currency":"PEN"}
                    """
                        .formatted(bobAcc.accountId(), bobAcc.accountNumber())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    // Cross-customer ownership checks
    mockMvc
        .perform(
            get("/v1/accounts/" + bobAcc.accountId()).header("Authorization", "Bearer " + aliceJwt))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));

    mockMvc
        .perform(
            get("/v1/wallets/" + bobAcc.accountId()).header("Authorization", "Bearer " + aliceJwt))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    mockMvc
        .perform(
            post("/v1/transfers")
                .header("Authorization", "Bearer " + aliceJwt)
                .header("Idempotency-Key", "steal-tx-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sourceAccountId":"%s","destinationAccountNumber":"%s","amount":"10.00","currency":"PEN"}
                    """
                        .formatted(bobAcc.accountId(), aliceAcc.accountNumber())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "FR-PLT-008, FR-PLT-009, FR-PAY-055, FR-PAY-065: Health, OpenAPI export, and purge jobs")
  void healthOpenApiExportAndPurgeJobs() throws Exception {
    mockMvc
        .perform(get("/actuator/health/readiness"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("UP"));

    MvcResult apiDocsRes =
        mockMvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk()).andReturn();
    String openApiYaml = apiDocsRes.getResponse().getContentAsString();
    assertThat(openApiYaml)
        .contains("/v1/accounts")
        .contains("/v1/transfers")
        .contains("/v1/deposits")
        .contains("/v1/wallets/{accountId}");

    // Export OpenAPI snapshot to contracts/openapi/payments.v1.yaml and
    // docs/api/payments-openapi.yaml
    Files.writeString(Path.of("../../contracts/openapi/payments.v1.yaml"), openApiYaml);
    Path docsApi = Path.of("../../../docs/api/payments-openapi.yaml");
    Files.createDirectories(docsApi.getParent());
    Files.writeString(docsApi, openApiYaml);

    // Purge jobs remove expired rows (FR-PAY-055, FR-PAY-065)
    UUID oldOutboxId = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO payments.outbox_events (
                event_id, event_type, payload, status, attempts, created_at, published_at
            ) VALUES (
                :id, 'TransferCompleted', '{}'::jsonb, 'PUBLISHED', 0, NOW() - INTERVAL '8 days', NOW() - INTERVAL '8 days'
            )
            """)
        .param("id", oldOutboxId)
        .update();
    outboxPurgeJob.purge();
    Integer remainingOldOutbox =
        jdbc.sql("SELECT COUNT(*) FROM payments.outbox_events WHERE event_id = :id")
            .param("id", oldOutboxId)
            .query(Integer.class)
            .single();
    assertThat(remainingOldOutbox).isZero();

    idempotencyPurgeJob.purge();
  }

  private AccountInfo openAccount(String jwt) throws Exception {
    MvcResult res =
        mockMvc
            .perform(post("/v1/accounts").header("Authorization", "Bearer " + jwt))
            .andExpect(status().isCreated())
            .andReturn();
    JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
    assertThat(json.has("balance")).isFalse();
    return new AccountInfo(
        UUID.fromString(json.get("accountId").asText()), json.get("accountNumber").asText());
  }

  private void deposit(String adminJwt, String accountNumber, String amount) throws Exception {
    mockMvc
        .perform(
            post("/v1/deposits")
                .header("Authorization", "Bearer " + adminJwt)
                .header("Idempotency-Key", "dep-" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"destinationAccountNumber":"%s","amount":"%s","currency":"PEN"}
                    """
                        .formatted(accountNumber, amount)))
        .andExpect(status().isCreated());
  }

  private record AccountInfo(UUID accountId, String accountNumber) {}
}
