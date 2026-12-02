package com.fincore.payments.transfers.application;

import com.fincore.payments.config.PaymentsProperties;
import com.fincore.payments.idempotency.application.IdempotencyService;
import com.fincore.payments.idempotency.domain.IdempotencyKey;
import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import com.fincore.payments.shared.domain.DomainException;
import com.fincore.payments.shared.domain.IdempotencyInProgressException;
import com.fincore.payments.shared.domain.IdempotencyKeyReusedException;
import com.fincore.payments.shared.security.CallerPrincipal;
import com.fincore.payments.transfers.application.TransferExecutionTxService.ExecutionOutcome;
import com.fincore.payments.transfers.application.TransferExecutionTxService.PostingCommand;
import com.fincore.payments.transfers.domain.TransferType;
import com.fincore.payments.transfers.domain.TransferValidator;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Coordinates transfer and deposit execution with validation, idempotency race handling, transient
 * DB retries, and metrics (FR-PAY-010, FR-PAY-020..026, FR-PAY-042, FR-PAY-050..054, NFR-OBS-002).
 */
@Service
public class TransferPostingService {

  private final TransferExecutionTxService txService;
  private final TransientDbRetryExecutor retryExecutor;
  private final IdempotencyService idempotencyService;
  private final PaymentsProperties paymentsProperties;
  private final MeterRegistry meterRegistry;

  public TransferPostingService(
      TransferExecutionTxService txService,
      TransientDbRetryExecutor retryExecutor,
      IdempotencyService idempotencyService,
      PaymentsProperties paymentsProperties,
      MeterRegistry meterRegistry) {
    this.txService = txService;
    this.retryExecutor = retryExecutor;
    this.idempotencyService = idempotencyService;
    this.paymentsProperties = paymentsProperties;
    this.meterRegistry = meterRegistry;
  }

  public ExecutionOutcome createTransfer(
      CallerPrincipal caller,
      String rawIdempotencyKey,
      UUID sourceAccountId,
      String destinationAccountNumber,
      String rawAmount,
      String rawCurrency,
      String rawReference) {
    IdempotencyKey key = IdempotencyKey.of(rawIdempotencyKey);
    TransferValidator.ValidatedAmount validated =
        TransferValidator.validateAmountAndCurrency(
            rawAmount, rawCurrency, paymentsProperties.maxTransferAmount(), true);
    String reference = TransferValidator.validateReference(rawReference);

    CanonicalTransferPayload canonical =
        new CanonicalTransferPayload(
            sourceAccountId,
            destinationAccountNumber,
            validated.money().formatted(),
            validated.currency().name(),
            reference);
    String fingerprint =
        idempotencyService.canonicalFingerprint("POST", "/v1/transfers", canonical);

    PostingCommand cmd =
        new PostingCommand(
            TransferType.TRANSFER,
            sourceAccountId,
            destinationAccountNumber,
            validated.money().amount(),
            validated.currency(),
            reference,
            caller.sub(),
            key.value(),
            fingerprint,
            currentCorrelationId());

    return executeWithMetricsAndRaceHandling(cmd);
  }

  public ExecutionOutcome createDeposit(
      CallerPrincipal caller,
      String rawIdempotencyKey,
      String destinationAccountNumber,
      String rawAmount,
      String rawCurrency,
      String rawReference) {
    IdempotencyKey key = IdempotencyKey.of(rawIdempotencyKey);
    TransferValidator.ValidatedAmount validated =
        TransferValidator.validateAmountAndCurrency(
            rawAmount, rawCurrency, paymentsProperties.maxTransferAmount(), false);
    String reference = TransferValidator.validateReference(rawReference);

    CanonicalDepositPayload canonical =
        new CanonicalDepositPayload(
            destinationAccountNumber,
            validated.money().formatted(),
            validated.currency().name(),
            reference);
    String fingerprint = idempotencyService.canonicalFingerprint("POST", "/v1/deposits", canonical);

    PostingCommand cmd =
        new PostingCommand(
            TransferType.DEPOSIT,
            TransferValidator.TREASURY_ACCOUNT_ID,
            destinationAccountNumber,
            validated.money().amount(),
            validated.currency(),
            reference,
            caller.sub(),
            key.value(),
            fingerprint,
            currentCorrelationId());

    return executeWithMetricsAndRaceHandling(cmd);
  }

  private ExecutionOutcome executeWithMetricsAndRaceHandling(PostingCommand cmd) {
    Timer.Sample sample = Timer.start(meterRegistry);
    String outcomeTag = "success";
    try {
      ExecutionOutcome outcome =
          retryExecutor.executeWithRetry(
              () -> {
                try {
                  return txService.execute(cmd);
                } catch (DuplicateKeyException raceEx) {
                  return resolveIdempotencyRace(cmd);
                }
              });
      if (!outcome.replayed()) {
        Counter.builder("fincore.transfers.completed")
            .tag("service", "payments-service")
            .tag("type", cmd.type().name())
            .register(meterRegistry)
            .increment();
      }
      return outcome;
    } catch (DomainException ex) {
      outcomeTag = "rejected";
      Counter.builder("fincore.transfers.rejected")
          .tag("service", "payments-service")
          .tag("reason", ex.errorCode().name())
          .register(meterRegistry)
          .increment();
      throw ex;
    } catch (RuntimeException ex) {
      outcomeTag = "error";
      throw ex;
    } finally {
      sample.stop(
          Timer.builder("fincore.transfers.duration")
              .tag("service", "payments-service")
              .tag("outcome", outcomeTag)
              .register(meterRegistry));
    }
  }

  private ExecutionOutcome resolveIdempotencyRace(PostingCommand cmd) {
    Optional<IdempotencyRecord> committed =
        idempotencyService.findCommitted(cmd.callerSub(), cmd.idempotencyKey());
    if (committed.isEmpty()) {
      throw new IdempotencyInProgressException(
          "An identical request with this Idempotency-Key is currently in progress");
    }
    IdempotencyRecord rec = committed.get();
    if (!rec.fingerprint().equals(cmd.fingerprint())) {
      throw new IdempotencyKeyReusedException(
          "Idempotency-Key was already used with a different request payload");
    }
    return new ExecutionOutcome(rec.responseStatus(), rec.responseBody(), true);
  }

  private static String currentCorrelationId() {
    String corr = MDC.get("correlationId");
    return (corr == null || corr.isBlank()) ? UUID.randomUUID().toString() : corr;
  }

  private record CanonicalTransferPayload(
      UUID sourceAccountId,
      String destinationAccountNumber,
      String amount,
      String currency,
      String reference) {}

  private record CanonicalDepositPayload(
      String destinationAccountNumber, String amount, String currency, String reference) {}
}
