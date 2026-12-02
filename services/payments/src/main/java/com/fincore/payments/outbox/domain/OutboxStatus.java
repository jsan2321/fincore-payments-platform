package com.fincore.payments.outbox.domain;

public enum OutboxStatus {
  PENDING,
  PUBLISHED,
  FAILED
}
