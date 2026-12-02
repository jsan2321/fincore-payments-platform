package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.ai.AiExplanationInput;
import com.fincore.risk.domain.ai.ExplanationResult;

/** Port for generating non-decisive human-readable alert explanations. */
public interface AiExplainer {

  ExplanationResult explain(AiExplanationInput input);
}
