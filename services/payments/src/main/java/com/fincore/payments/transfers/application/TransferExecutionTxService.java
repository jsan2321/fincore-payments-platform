package com.fincore.payments.transfers.application;

import com.fincore.payments.idempotency.application.IdempotencyPort;
import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import com.fincore.payments.ledger.application.LedgerPort;
import com.fincore.payments.outbox.application.OutboxPort;
import com.fincore.payments.outbox.domain.TransferCompletedPayload;
import com.fincore.payments.shared.domain.AccountNotActiveException;
import com.fincore.payments.shared.domain.AccountNotFoundException;
import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.shared.domain.ForbiddenOperationException;
import com.fincore.payments.shared.domain.IdempotencyKeyReusedException;
import com.fincore.payments.shared.domain.InsufficientFundsException;
import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.shared.domain.SameAccountException;
import com.fincore.payments.transfers.domain.Transfer;
import com.fincore.payments.transfers.domain.TransferStatus;
import com.fincore.payments.transfers.domain.TransferType;
import com.fincore.payments.wallets.application.AccountRegistryPort;
import com.fincore.payments.wallets.application.WalletRepository;
import com.fincore.payments.wallets.application.WalletRepository.LockedWallet;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import com.fincore.payments.wallets.domain.WalletType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Executes a transfer or deposit inside a single PostgreSQL transaction (FR-PAY-025, FR-PAY-040,
 * FR-PAY-051, FR-PAY-060).
 */
@Service
public class TransferExecutionTxService {

  private final AccountRegistryPort accountRegistryPort;
  private final WalletRepository walletRepository;
  private final TransferRepository transferRepository;
  private final LedgerPort ledgerPort;
  private final OutboxPort outboxPort;
  private final IdempotencyPort idempotencyPort;
  private final PostPostingHook postPostingHook;
  private final ObjectMapper objectMapper;

  public TransferExecutionTxService(
      AccountRegistryPort accountRegistryPort,
      WalletRepository walletRepository,
      TransferRepository transferRepository,
      LedgerPort ledgerPort,
      OutboxPort outboxPort,
      IdempotencyPort idempotencyPort,
      ObjectProvider<PostPostingHook> postPostingHookProvider,
      ObjectMapper objectMapper) {
    this.accountRegistryPort = accountRegistryPort;
    this.walletRepository = walletRepository;
    this.transferRepository = transferRepository;
    this.ledgerPort = ledgerPort;
    this.outboxPort = outboxPort;
    this.idempotencyPort = idempotencyPort;
    this.postPostingHook = postPostingHookProvider.getIfAvailable(() -> transferId -> {});
    this.objectMapper = objectMapper;
  }

  @Transactional
  public ExecutionOutcome execute(PostingCommand cmd) {
    Optional<IdempotencyRecord> existing =
        idempotencyPort.find(cmd.callerSub(), cmd.idempotencyKey());
    if (existing.isPresent()) {
      IdempotencyRecord rec = existing.get();
      if (!rec.fingerprint().equals(cmd.fingerprint())) {
        throw new IdempotencyKeyReusedException(
            "Idempotency-Key was already used with a different request payload");
      }
      return new ExecutionOutcome(rec.responseStatus(), rec.responseBody(), true);
    }

    if (cmd.type() == TransferType.TRANSFER) {
      AccountRegistryEntry sourceAccount =
          accountRegistryPort
              .findAccountById(cmd.sourceAccountId())
              .orElseThrow(() -> new AccountNotFoundException("Source account not found"));
      if (!sourceAccount.isOwnedBy(cmd.callerSub())) {
        throw new ForbiddenOperationException("Caller does not own the source account");
      }
    }

    AccountRegistryEntry destinationAccount =
        accountRegistryPort
            .findAccountByNumber(cmd.destinationAccountNumber())
            .filter(a -> !"SYSTEM".equals(a.ownerId()))
            .orElseThrow(() -> new AccountNotFoundException("Destination account not found"));

    UUID sourceId = cmd.sourceAccountId();
    UUID destId = destinationAccount.accountId();
    if (sourceId.equals(destId)) {
      throw new SameAccountException("Source and destination accounts must differ");
    }

    // Deterministic ascending UUID lock ordering to prevent AB/BA deadlocks (FR-PAY-040, TS-03)
    UUID firstId = sourceId.compareTo(destId) < 0 ? sourceId : destId;
    UUID secondId = sourceId.compareTo(destId) < 0 ? destId : sourceId;
    List<LockedWallet> locked = walletRepository.lockWalletsOrdered(firstId, secondId);
    Map<UUID, LockedWallet> byId =
        locked.stream().collect(Collectors.toMap(LockedWallet::accountId, Function.identity()));

    LockedWallet sourceWallet = byId.get(sourceId);
    LockedWallet destWallet = byId.get(destId);
    if (sourceWallet == null) {
      throw new AccountNotFoundException("Source account not found");
    }
    if (destWallet == null) {
      throw new AccountNotFoundException("Destination account not found");
    }

    if (cmd.type() == TransferType.TRANSFER && !sourceWallet.ownerId().equals(cmd.callerSub())) {
      throw new ForbiddenOperationException("Caller does not own the source account");
    }
    if (sourceWallet.status() != AccountStatus.ACTIVE
        || destWallet.status() != AccountStatus.ACTIVE) {
      throw new AccountNotActiveException("Source or destination account is not ACTIVE");
    }
    if (sourceWallet.type() != WalletType.SYSTEM
        && sourceWallet.balance().compareTo(cmd.amount()) < 0) {
      throw new InsufficientFundsException("Insufficient funds in source wallet");
    }

    Instant now = Instant.now();
    UUID transferId = UUID.randomUUID();
    Transfer transfer =
        new Transfer(
            transferId,
            cmd.type(),
            sourceId,
            destId,
            cmd.amount(),
            cmd.currency(),
            TransferStatus.COMPLETED,
            cmd.reference(),
            cmd.callerSub(),
            cmd.correlationId(),
            now);

    transferRepository.insert(transfer);
    ledgerPort.recordDoubleEntry(transferId, sourceId, destId, cmd.amount(), now);
    walletRepository.adjustBalance(sourceId, cmd.amount().negate());
    walletRepository.adjustBalance(destId, cmd.amount());

    postPostingHook.afterPosting(transferId);

    TransferCompletedPayload eventPayload =
        new TransferCompletedPayload(
            transferId,
            cmd.type().name(),
            sourceId,
            sourceWallet.ownerId(),
            destId,
            Money.format(cmd.amount()),
            cmd.currency().name(),
            now);
    outboxPort.enqueueTransferCompleted(cmd.correlationId(), eventPayload);

    String responseJson = serializeResponse(transfer);
    idempotencyPort.insert(
        new IdempotencyRecord(
            cmd.callerSub(),
            cmd.idempotencyKey(),
            cmd.fingerprint(),
            transferId,
            201,
            responseJson,
            now));

    return new ExecutionOutcome(201, responseJson, false);
  }

  private String serializeResponse(Transfer transfer) {
    if (transfer.type() == TransferType.DEPOSIT) {
      return objectMapper.writeValueAsString(
          new DepositResult(
              transfer.id(),
              transfer.type().name(),
              transfer.status().name(),
              Money.format(transfer.amount()),
              transfer.currency().name(),
              transfer.createdAt()));
    }
    return objectMapper.writeValueAsString(
        new TransferResult(
            transfer.id(),
            transfer.status().name(),
            Money.format(transfer.amount()),
            transfer.currency().name(),
            transfer.createdAt()));
  }

  public record PostingCommand(
      TransferType type,
      UUID sourceAccountId,
      String destinationAccountNumber,
      BigDecimal amount,
      Currency currency,
      String reference,
      String callerSub,
      String idempotencyKey,
      String fingerprint,
      String correlationId) {}

  public record ExecutionOutcome(int status, String bodyJson, boolean replayed) {}

  public record TransferResult(
      UUID transferId, String status, String amount, String currency, Instant createdAt) {}

  public record DepositResult(
      UUID transferId,
      String type,
      String status,
      String amount,
      String currency,
      Instant createdAt) {}
}
