package com.fincore.risk.api.security;

/** Abstraction over JWT authentication for handler unit/integration tests. */
@FunctionalInterface
public interface TokenAuthenticator {

  CallerIdentity verifyBearerHeader(String authorizationHeader);
}
