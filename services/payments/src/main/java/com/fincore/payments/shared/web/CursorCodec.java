package com.fincore.payments.shared.web;

import com.fincore.payments.shared.domain.DomainException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/** Encodes and decodes opaque keyset pagination cursors ({@code createdAt|uuid}). */
public final class CursorCodec {

  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

  private CursorCodec() {}

  public record Cursor(Instant createdAt, UUID id) {}

  public static String encode(Instant createdAt, UUID id) {
    String raw = createdAt.toString() + "|" + id;
    return ENCODER.encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  public static Cursor decode(String cursor) {
    if (cursor == null || cursor.isBlank()) {
      return null;
    }
    try {
      String decoded = new String(DECODER.decode(cursor), StandardCharsets.UTF_8);
      int sep = decoded.indexOf('|');
      if (sep <= 0 || sep >= decoded.length() - 1) {
        throw DomainException.validation("Invalid pagination cursor");
      }
      Instant ts = Instant.parse(decoded.substring(0, sep));
      UUID id = UUID.fromString(decoded.substring(sep + 1));
      return new Cursor(ts, id);
    } catch (IllegalArgumentException | java.time.format.DateTimeParseException ex) {
      throw DomainException.validation("Invalid pagination cursor");
    }
  }
}
