package com.fincore.payments.shared.security;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** Authenticated caller identity derived solely from validated JWT claims (FR-PLT-003). */
public record CallerPrincipal(String sub, boolean isCustomer, boolean isAnalyst, boolean isAdmin) {

  public static CallerPrincipal from(Authentication authentication) {
    String sub =
        (authentication.getPrincipal() instanceof Jwt jwt)
            ? jwt.getSubject()
            : authentication.getName();
    Set<String> roles =
        authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());
    return new CallerPrincipal(
        sub,
        roles.contains("ROLE_CUSTOMER"),
        roles.contains("ROLE_ANALYST"),
        roles.contains("ROLE_ADMIN"));
  }
}
