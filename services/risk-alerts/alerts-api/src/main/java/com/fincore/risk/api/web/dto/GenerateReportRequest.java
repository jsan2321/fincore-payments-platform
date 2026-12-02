package com.fincore.risk.api.web.dto;

/** Request payload for {@code POST /v1/reports}. */
public record GenerateReportRequest(String date) {}
