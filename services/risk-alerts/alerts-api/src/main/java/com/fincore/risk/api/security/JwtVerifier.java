package com.fincore.risk.api.security;

import com.fincore.risk.domain.shared.DomainException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSKeySelector;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.ConfigurableJWTProcessor;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Defense-in-depth JWT signature, issuer, audience, and expiry validator using Nimbus JOSE+JWT .
 */
public class JwtVerifier implements TokenAuthenticator {

  private final ConfigurableJWTProcessor<SecurityContext> jwtProcessor;

  public JwtVerifier(String issuerUri, String audience, String jwksUri) {
    try {
      JWKSource<SecurityContext> keySource =
          JWKSourceBuilder.create(URI.create(jwksUri).toURL()).build();
      ConfigurableJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
      JWSKeySelector<SecurityContext> selector =
          new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keySource);
      processor.setJWSKeySelector(selector);
      processor.setJWTClaimsSetVerifier(
          new DefaultJWTClaimsVerifier<>(
              new JWTClaimsSet.Builder().issuer(issuerUri).audience(audience).build(),
              new HashSet<>(Set.of("sub", "exp"))));
      this.jwtProcessor = processor;
    } catch (MalformedURLException ex) {
      throw new IllegalArgumentException("Invalid JWKS URI: " + jwksUri, ex);
    }
  }

  @Override
  public CallerIdentity verifyBearerHeader(String authorizationHeader) {
    if (authorizationHeader == null || !authorizationHeader.startsWith("Bearer ")) {
      throw DomainException.unauthenticated("Missing or malformed Bearer token");
    }
    String token = authorizationHeader.substring("Bearer ".length()).trim();
    if (token.isEmpty()) {
      throw DomainException.unauthenticated("Empty Bearer token");
    }
    try {
      JWTClaimsSet claims = jwtProcessor.process(token, null);
      String sub = claims.getSubject();
      if (sub == null || sub.isBlank()) {
        throw DomainException.unauthenticated("JWT missing sub claim");
      }
      Set<String> groups = extractGroups(claims.getClaim("cognito:groups"));
      return new CallerIdentity(sub, groups);
    } catch (DomainException ex) {
      throw ex;
    } catch (Exception ex) {
      throw DomainException.unauthenticated("Invalid or expired JWT");
    }
  }

  private static Set<String> extractGroups(Object raw) {
    if (raw == null) {
      return Set.of();
    }
    if (raw instanceof Collection<?> col) {
      Set<String> out = new HashSet<>();
      for (Object o : col) {
        if (o != null) {
          out.add(o.toString());
        }
      }
      return Set.copyOf(out);
    }
    String str = raw.toString().trim();
    if (str.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(Arrays.asList(str.split("[,\\s]+")));
  }
}
