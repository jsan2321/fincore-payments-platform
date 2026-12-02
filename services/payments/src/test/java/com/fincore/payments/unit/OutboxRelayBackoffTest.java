package com.fincore.payments.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fincore.payments.config.OutboxProperties;
import com.fincore.payments.outbox.application.OutboxEventStub;
import com.fincore.payments.outbox.application.OutboxRelayService;
import com.fincore.payments.outbox.application.OutboxRelayTestHelper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class OutboxRelayBackoffTest {

  @Test
  void backoffGrowsExponentiallyAndCapsAtMaxBackoff() {
    OutboxProperties props =
        new OutboxProperties(
            true, 500L, 10, 10, 2L, 60L, 7, new OutboxProperties.Queues("http://localhost/q"));
    OutboxRelayService relay =
        new OutboxRelayService(
            new OutboxEventStub(),
            batch -> java.util.Set.of(),
            props,
            new ObjectMapper(),
            new SimpleMeterRegistry());

    assertThat(OutboxRelayTestHelper.computeBackoff(relay, 1)).isEqualTo(2L);
    assertThat(OutboxRelayTestHelper.computeBackoff(relay, 2)).isEqualTo(4L);
    assertThat(OutboxRelayTestHelper.computeBackoff(relay, 3)).isEqualTo(8L);
    assertThat(OutboxRelayTestHelper.computeBackoff(relay, 6)).isEqualTo(60L);
    assertThat(OutboxRelayTestHelper.computeBackoff(relay, 15)).isEqualTo(60L);
  }
}
