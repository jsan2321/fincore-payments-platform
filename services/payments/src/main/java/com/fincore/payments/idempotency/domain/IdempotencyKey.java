package com.fincore.payments.idempotency.domain;

import com.fincore.payments.shared.domain.IdempotencyKeyMissingException;
import com.fincore.payments.shared.domain.ValidationException;
import java.util.regex.Pattern;

/** Validates {@code Idempotency-Key} format per FR-PAY-050 (16–64 printable ASCII). */
public record IdempotencyKey(String value) {

  private static final Pattern VALID_KEY = Pattern.compile("^[\\x21-\\x7E]{16,64}$");

  public IdempotencyKey {
    if (value == null || value.isBlank()) {
      throw new IdempotencyKeyMissingException("Idempotency-Key header is required");
    }
    if (!VALID_KEY.matcher(value).matches()) {
      throw new ValidationException(
          "Idempotency-Key must be 16 to 64 printable ASCII characters without whitespace");
    }
  }

  public static IdempotencyKey of(String raw) {
    return new IdempotencyKey(raw);
  }
}
