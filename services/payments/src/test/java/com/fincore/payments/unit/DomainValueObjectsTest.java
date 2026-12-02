package com.fincore.payments.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fincore.payments.idempotency.domain.IdempotencyKey;
import com.fincore.payments.idempotency.domain.IdempotencyRecord;
import com.fincore.payments.idempotency.domain.RequestFingerprint;
import com.fincore.payments.ledger.domain.EntryDirection;
import com.fincore.payments.ledger.domain.LedgerEntry;
import com.fincore.payments.outbox.domain.EventEnvelope;
import com.fincore.payments.outbox.domain.OutboxEvent;
import com.fincore.payments.outbox.domain.OutboxStatus;
import com.fincore.payments.outbox.domain.TransferCompletedPayload;
import com.fincore.payments.shared.domain.AccountNumber;
import com.fincore.payments.shared.domain.Currency;
import com.fincore.payments.shared.domain.DomainException;
import com.fincore.payments.shared.domain.ErrorCode;
import com.fincore.payments.shared.domain.Money;
import com.fincore.payments.shared.web.CursorCodec;
import com.fincore.payments.transfers.domain.Transfer;
import com.fincore.payments.transfers.domain.TransferStatus;
import com.fincore.payments.transfers.domain.TransferType;
import com.fincore.payments.transfers.domain.TransferValidator;
import com.fincore.payments.wallets.domain.AccountRegistryEntry;
import com.fincore.payments.wallets.domain.AccountStatus;
import com.fincore.payments.wallets.domain.Wallet;
import com.fincore.payments.wallets.domain.WalletType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DomainValueObjectsTest {

  @Test
  void moneyRejectsMoreThanTwoDecimalsAndFormatsCorrectly() {
    Money valid = Money.parsePositive("250.5");
    assertThat(valid.formatted()).isEqualTo("250.50");
    assertThat(valid.compareTo(Money.of(new BigDecimal("250.50")))).isZero();
    assertThat(valid.isGreaterThan(Money.of(new BigDecimal("100.00")))).isTrue();
    assertThat(Money.format(null)).isEqualTo("0.00");

    assertErrorCode(() -> Money.parsePositive("10.123"), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(() -> Money.parsePositive("0.00"), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(() -> Money.parsePositive("-5.00"), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(() -> Money.parsePositive("not-a-number"), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(() -> Money.parsePositive(" "), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(() -> Money.of(new BigDecimal("1.005")), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void currencyOnlyAllowsPen() {
    assertThat(Currency.parse("pen")).isEqualTo(Currency.PEN);
    assertErrorCode(() -> Currency.parse("USD"), ErrorCode.CURRENCY_NOT_SUPPORTED);
    assertErrorCode(() -> Currency.parse(" "), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void accountNumberValidatesAndMasks() {
    AccountNumber num = new AccountNumber("FC0000000042");
    assertThat(num.masked()).isEqualTo("FC********42");
    assertThat(AccountNumber.mask("bad")).isEqualTo("FC**********");
    assertErrorCode(() -> new AccountNumber("12345"), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void idempotencyKeyAndFingerprintWorkDeterministically() {
    assertErrorCode(() -> IdempotencyKey.of(null), ErrorCode.IDEMPOTENCY_KEY_MISSING);
    assertErrorCode(() -> IdempotencyKey.of("short"), ErrorCode.VALIDATION_ERROR);
    assertErrorCode(
        () -> IdempotencyKey.of("contains spaces in key 123456"), ErrorCode.VALIDATION_ERROR);

    IdempotencyKey valid = IdempotencyKey.of("5b0e9c3a-2f1d-4c6e-8a77-0d1c2e3f4a5b");
    assertThat(valid.value()).hasSize(36);

    String fp1 = RequestFingerprint.sha256Hex("POST", "/v1/transfers", "{\"a\":1}");
    String fp2 = RequestFingerprint.sha256Hex("POST", "/v1/transfers", "{\"a\":1}");
    String fp3 = RequestFingerprint.sha256Hex("POST", "/v1/transfers", "{\"a\":2}");
    assertThat(fp1).hasSize(64).isEqualTo(fp2).isNotEqualTo(fp3);
  }

  @Test
  void transferValidatorEnforcesLimitAndReferenceLength() {
    BigDecimal max = new BigDecimal("50000.00");
    TransferValidator.ValidatedAmount ok =
        TransferValidator.validateAmountAndCurrency("50000.00", "PEN", max, true);
    assertThat(ok.money().formatted()).isEqualTo("50000.00");

    assertErrorCode(
        () -> TransferValidator.validateAmountAndCurrency("50000.01", "PEN", max, true),
        ErrorCode.LIMIT_EXCEEDED);

    assertThat(TransferValidator.validateReference("  Rent  ")).isEqualTo("Rent");
    assertThat(TransferValidator.validateReference("   ")).isNull();
    assertThat(TransferValidator.validateReference(null)).isNull();
    assertErrorCode(
        () -> TransferValidator.validateReference("x".repeat(141)), ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void walletAndRegistryModelsAndErrorCodesWork() {
    UUID id = UUID.randomUUID();
    Instant now = Instant.now();
    Wallet customer = new Wallet(id, new BigDecimal("100.0000"), WalletType.CUSTOMER, now);
    Wallet system = new Wallet(id, new BigDecimal("-500.0000"), WalletType.SYSTEM, now);
    assertThat(customer.hasSufficientFunds(new BigDecimal("100.00"))).isTrue();
    assertThat(customer.hasSufficientFunds(new BigDecimal("100.01"))).isFalse();
    assertThat(system.hasSufficientFunds(new BigDecimal("999999.00"))).isTrue();

    AccountRegistryEntry entry =
        new AccountRegistryEntry(
            id, "FC0000000001", "sub-1", Currency.PEN, AccountStatus.ACTIVE, 1L, now, now);
    assertThat(entry.isActive()).isTrue();
    assertThat(entry.isOwnedBy("sub-1")).isTrue();
    assertThat(entry.isOwnedBy("sub-2")).isFalse();

    assertThat(ErrorCode.INSUFFICIENT_FUNDS.problemTypeUri())
        .isEqualTo("https://fincore.example/problems/insufficient-funds");
    assertThat(DomainException.of(ErrorCode.ACCOUNT_NOT_ACTIVE, "frozen").errorCode())
        .isEqualTo(ErrorCode.ACCOUNT_NOT_ACTIVE);
    assertThat(DomainException.sameAccount("same").errorCode()).isEqualTo(ErrorCode.SAME_ACCOUNT);
    assertThat(DomainException.transferNotFound("missing").errorCode())
        .isEqualTo(ErrorCode.TRANSFER_NOT_FOUND);

    String encoded = CursorCodec.encode(now, id);
    CursorCodec.Cursor decoded = CursorCodec.decode(encoded);
    assertThat(decoded.createdAt()).isEqualTo(now);
    assertThat(decoded.id()).isEqualTo(id);
    assertThat(CursorCodec.decode(null)).isNull();
    assertErrorCode(() -> CursorCodec.decode("not-base64-!!!"), ErrorCode.VALIDATION_ERROR);

    LedgerEntry le =
        new LedgerEntry(id, id, id, EntryDirection.DEBIT, new BigDecimal("10.00"), now);
    Transfer tr =
        new Transfer(
            id,
            TransferType.TRANSFER,
            id,
            id,
            new BigDecimal("10.00"),
            Currency.PEN,
            TransferStatus.COMPLETED,
            null,
            "sub-1",
            "corr-1",
            now);
    OutboxEvent oe =
        new OutboxEvent(1L, id, "TransferCompleted", "{}", OutboxStatus.PENDING, 0, now, now, null);
    EventEnvelope<TransferCompletedPayload> env =
        new EventEnvelope<>(
            id,
            "TransferCompleted",
            1,
            now,
            "corr-1",
            "payments-service",
            new TransferCompletedPayload(id, "TRANSFER", id, "sub-1", id, "10.00", "PEN", now));
    IdempotencyRecord rec =
        new IdempotencyRecord("sub-1", "key-1234567890123", fp(), id, 201, "{}", now);
    assertThat(le.direction()).isEqualTo(EntryDirection.DEBIT);
    assertThat(tr.status()).isEqualTo(TransferStatus.COMPLETED);
    assertThat(oe.status()).isEqualTo(OutboxStatus.PENDING);
    assertThat(env.payload().amount()).isEqualTo("10.00");
    assertThat(rec.responseStatus()).isEqualTo(201);
  }

  private static void assertErrorCode(
      org.assertj.core.api.ThrowableAssert.ThrowingCallable action, ErrorCode expected) {
    assertThatThrownBy(action)
        .isInstanceOf(DomainException.class)
        .extracting(ex -> ((DomainException) ex).errorCode())
        .isEqualTo(expected);
  }

  private static String fp() {
    return "0".repeat(64);
  }
}
