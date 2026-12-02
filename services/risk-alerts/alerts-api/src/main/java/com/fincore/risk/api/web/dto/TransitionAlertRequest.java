package com.fincore.risk.api.web.dto;

/** Request payload for {@code PATCH /v1/alerts/{id}}. */
public record TransitionAlertRequest(String status, String note, Long expectedVersion) {}
