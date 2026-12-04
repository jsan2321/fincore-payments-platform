package com.fincore.risk.adapters.out.bedrock;

import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;
import com.fincore.risk.domain.alerts.ExplanationContent;
import com.fincore.risk.domain.alerts.ExplanationSource;
import com.fincore.risk.domain.alerts.ExplanationStatus;
import com.fincore.risk.domain.alerts.IndicatorExplanation;
import com.fincore.risk.domain.ports.AiExplainer;
import java.util.List;

/** Deterministic template explainer used in local/CI environments and as Bedrock fallback . */
public class StubExplainer implements AiExplainer {

  public static final String PROMPT_VERSION = PromptLoader.DEFAULT_VERSION;
  public static final String DISCLAIMER =
      "Automated risk template summary for human analyst review only. This is not a fraud determination and no automated action was taken.";

  private final boolean asFallback;

  public StubExplainer() {
    this(false);
  }

  public StubExplainer(boolean asFallback) {
    this.asFallback = asFallback;
  }

  @Override
  public ExplanationResult explain(AiExplanationInput input) {
    String summary =
        "Alert flagged for review ("
            + input.level()
            + ", score "
            + input.score()
            + ", rule set "
            + input.ruleSetVersion()
            + ") due to triggered deterministic risk indicators.";

    List<IndicatorExplanation> indicatorExplanations =
        input.indicators().stream()
            .map(ind -> new IndicatorExplanation(ind, describeIndicator(ind, input)))
            .toList();

    List<String> steps =
        List.of(
            "Review recent account transfer history before taking any action.",
            "Confirm destination legitimacy with the account owner if unfamiliar.");

    return new ExplanationResult(
        asFallback ? ExplanationStatus.FALLBACK : ExplanationStatus.READY,
        ExplanationSource.TEMPLATE,
        PROMPT_VERSION,
        null,
        new ExplanationContent(summary, indicatorExplanations, steps, DISCLAIMER));
  }

  private static String describeIndicator(String code, AiExplanationInput input) {
    return switch (code) {
      case "UNUSUAL_AMOUNT" ->
          input.amountToMeanRatio() != null
              ? "UNUSUAL_AMOUNT triggered: transfer amount is "
                  + input.amountToMeanRatio()
                  + "x above historical average ("
                  + input.historicalTransferCountBucket()
                  + ")."
              : "UNUSUAL_AMOUNT triggered against historical account baseline.";
      case "LARGE_AMOUNT" ->
          "LARGE_AMOUNT triggered: transfer falls in amount bucket " + input.amountBucket() + ".";
      case "HIGH_FREQUENCY" ->
          "HIGH_FREQUENCY triggered: "
              + input.recentTransferCount10m()
              + " transfers observed within the short frequency window.";
      case "NEW_BENEFICIARY" ->
          "NEW_BENEFICIARY triggered: destination has not appeared in recent known recipients.";
      case "ODD_HOURS" ->
          "ODD_HOURS triggered: transfer occurred during time bucket "
              + input.timeOfDayBucket()
              + ".";
      default -> code + " indicator triggered by rule set " + input.ruleSetVersion() + ".";
    };
  }
}
