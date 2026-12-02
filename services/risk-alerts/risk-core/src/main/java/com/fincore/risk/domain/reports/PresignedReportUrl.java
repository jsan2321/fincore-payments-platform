package com.fincore.risk.domain.reports;

import java.time.Instant;

/** Pre-signed S3 download URL response for a daily report. */
public record PresignedReportUrl(String reportId, String downloadUrl, Instant expiresAt) {}
