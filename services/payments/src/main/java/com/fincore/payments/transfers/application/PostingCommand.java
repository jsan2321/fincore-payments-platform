package com.fincore.payments.transfers.application;

import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.transfers.domain.TransferType;
import java.math.BigDecimal;
import java.util.UUID;

/** Command passed into {@link TransferExecutionTxService} for atomic ledger posting. */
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
