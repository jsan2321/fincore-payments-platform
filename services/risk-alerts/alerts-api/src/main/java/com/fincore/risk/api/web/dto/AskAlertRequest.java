package com.fincore.risk.api.web.dto;

/** Request payload for {@code POST /v1/alerts/{id}/ask}. */
public record AskAlertRequest(String question) {}
