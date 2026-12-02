package com.fincore.payments.outbox.application;

public final class OutboxRelayTestHelper {
  private OutboxRelayTestHelper() {}

  public static long computeBackoff(OutboxRelayService service, int attempts) {
    return service.computeBackoffSeconds(attempts);
  }
}
