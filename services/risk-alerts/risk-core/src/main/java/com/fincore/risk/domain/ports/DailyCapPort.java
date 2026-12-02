package com.fincore.risk.domain.ports;

import java.time.LocalDate;

/** Atomic daily Bedrock invocation quota gate. */
public interface DailyCapPort {

  boolean tryConsumeQuota(LocalDate dateUtc, int cap);
}
