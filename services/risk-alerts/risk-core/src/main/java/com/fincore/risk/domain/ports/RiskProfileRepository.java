package com.fincore.risk.domain.ports;

import com.fincore.risk.domain.scoring.BehaviorProfile;
import java.util.Optional;

/** Read port for per-account behavior profiles. */
public interface RiskProfileRepository {

  Optional<BehaviorProfile> findByAccountId(String accountId);
}
