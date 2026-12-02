package com.fincore.payments.idempotency.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Computes SHA-256 fingerprint of HTTP method, path, and canonical body (FR-PAY-051). */
public final class RequestFingerprint {

  private RequestFingerprint() {}

  public static String sha256Hex(String method, String path, String canonicalBody) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      String input = method + "\n" + path + "\n" + (canonicalBody == null ? "" : canonicalBody);
      byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }
}
