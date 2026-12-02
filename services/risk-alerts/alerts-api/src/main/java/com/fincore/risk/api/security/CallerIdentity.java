package com.fincore.risk.api.security;

import java.util.Set;

/** Authenticated caller extracted from validated RS256 Cognito/dev JWT. */
public record CallerIdentity(String sub, Set<String> groups) {

  public boolean hasAnyRole(String... allowed) {
    for (String role : allowed) {
      if (groups.contains(role)) {
        return true;
      }
    }
    return false;
  }
}
