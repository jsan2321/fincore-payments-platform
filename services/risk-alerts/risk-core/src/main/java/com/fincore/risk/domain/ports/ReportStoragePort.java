package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.reports.DailyReport;
import com.fincore.risk.domain.reports.PresignedReportUrl;
import java.time.Duration;
import java.util.Optional;

/** Object storage port for daily summary JSON reports and pre-signed downloads. */
public interface ReportStoragePort {

  void storeReport(DailyReport report);

  Optional<PresignedReportUrl> presignDownload(String reportId, Duration validFor);
}
