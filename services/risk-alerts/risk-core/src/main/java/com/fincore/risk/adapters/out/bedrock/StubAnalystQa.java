package com.fincore.risk.adapters.out.bedrock;

import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.ai.AnalystQaInput;
import com.fincore.risk.domain.ai.IndicatorSummary;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.ports.AnalystQaPort;
import java.util.List;
import java.util.Locale;

/** Deterministic template responder for analyst Q&amp;A in local/CI mode and Bedrock fallback. */
public class StubAnalystQa implements AnalystQaPort {

  public static final String PROMPT_VERSION = PromptLoader.DEFAULT_QA_VERSION;
  public static final String DISCLAIMER =
      "Automated analyst Q&A template summary for human review only. This is not a fraud determination and no automated action was taken.";

  @Override
  public AnalystQaAnswer answer(AnalystQaInput input) {
    List<String> citedSignals = input.indicators().stream().map(IndicatorSummary::code).toList();
    String indicatorSummary =
        input.indicators().isEmpty()
            ? "none"
            : input.indicators().stream()
                .map(i -> i.code() + " (+" + i.points() + ": " + i.detail() + ")")
                .reduce((a, b) -> a + "; " + b)
                .orElse("none");

    String q = input.question().toLowerCase(Locale.ROOT);
    StringBuilder answer = new StringBuilder();
    answer
        .append("Alert is currently ")
        .append(input.status())
        .append(" with ")
        .append(input.level())
        .append(" deterministic score ")
        .append(input.score())
        .append(" (rule set ")
        .append(input.ruleSetVersion())
        .append("). Triggered signals: ")
        .append(indicatorSummary)
        .append(". Account history bucket is ")
        .append(input.historicalTransferCountBucket())
        .append(" with ")
        .append(input.knownDestinationsCount())
        .append(" known destinations.");

    if (q.contains("amount") || q.contains("unusual") || q.contains("large")) {
      answer.append(
          " Amount-related rules compare the transfer against the account's prior Welford baseline (when at least 5 prior transfers exist) and the configured large-transfer threshold.");
    } else if (q.contains("beneficiary") || q.contains("destination") || q.contains("recipient")) {
      answer.append(
          " Destination checks evaluate whether the recipient appeared in prior known destinations or trusted beneficiaries.");
    } else if (q.contains("frequency")
        || q.contains("burst")
        || q.contains("hour")
        || q.contains("time")) {
      answer.append(
          " Timing and frequency checks evaluate short-window transfer bursts and off-peak America/Lima hours.");
    } else {
      answer.append(
          " Exact transfer amounts, timestamps, and customer identifiers are excluded by data minimization and should be verified in the ledger view.");
    }

    List<String> followUps =
        List.of(
            "Verify recent ledger movements and recipient familiarity in the core ledger view.",
            "Record an analyst note before transitioning the alert to DISMISSED or CONFIRMED.");

    return new AnalystQaAnswer(
        answer.toString(),
        citedSignals,
        followUps,
        DISCLAIMER,
        ExplanationSource.TEMPLATE,
        PROMPT_VERSION,
        null);
  }
}
