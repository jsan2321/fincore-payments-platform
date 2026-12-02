package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.ai.AnalystQaAnswer;
import com.fincore.risk.domain.ai.AnalystQaInput;

/** Outbound port for grounded analyst Q&amp;A on an existing risk alert. */
public interface AnalystQaPort {

  AnalystQaAnswer answer(AnalystQaInput input);
}
