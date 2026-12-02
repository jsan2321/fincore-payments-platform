package com.fincore.risk.domain.ports;

import java.util.Set;
import java.util.UUID;

/** Read port for trusted beneficiary destinations. */
public interface TrustedBeneficiaryRepository {

  Set<UUID> findTrustedDestinations(String ownerId);
}
