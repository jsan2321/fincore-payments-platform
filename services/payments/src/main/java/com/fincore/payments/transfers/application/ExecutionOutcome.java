package com.fincore.payments.transfers.application;

/** Result of a committed or idempotently replayed transfer or deposit. */
public record ExecutionOutcome(int status, String bodyJson, boolean replayed) {}
