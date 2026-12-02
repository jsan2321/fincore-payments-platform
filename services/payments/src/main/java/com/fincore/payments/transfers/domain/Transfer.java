package com.fincore.payments.transfers.domain;

import com.fincore.payments.shared.domain.Currency;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable transfer / deposit record (FR-PAY-020, FR-PAY-073). */
public record Transfer(
    UUID id,
    TransferType type,
    UUID sourceAccountId,
    UUID destinationAccountId,
    BigDecimal amount,
    Currency currency,
    TransferStatus status,
    String reference,
    String caller,
    String correlationId,
    Instant createdAt) {}
