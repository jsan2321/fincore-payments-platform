package com.fincore.risk.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fincore.risk.api.security.CallerIdentity;
import com.fincore.risk.api.security.JwtVerifier;
import com.fincore.risk.domain.shared.DomainException;
import com.fincore.risk.domain.shared.ErrorCode;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class JwtVerifierTest {

  private static HttpServer jwksServer;
  private static RSAKey rsaJwk;
  private static String jwksUrl;

  @BeforeAll
  static void startJwksServer() throws Exception {
    rsaJwk = new RSAKeyGenerator(2048).keyID("kid-1").generate();
    String jwksJson = new JWKSet(rsaJwk.toPublicJWK()).toString();
    jwksServer = HttpServer.create(new InetSocketAddress(0), 0);
    jwksServer.createContext(
        "/.well-known/jwks.json",
        exchange -> {
          byte[] bytes = jwksJson.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
          }
        });
    jwksServer.start();
    jwksUrl = "http://localhost:" + jwksServer.getAddress().getPort() + "/.well-known/jwks.json";
  }

  @AfterAll
  static void stopServer() {
    if (jwksServer != null) {
      jwksServer.stop(0);
    }
  }

  @Test
  void validatesSignatureIssuerAudienceExpiryAndExtractsGroups() throws Exception {
    JwtVerifier verifier = new JwtVerifier("http://issuer.local", "fincore-local", jwksUrl);
    String valid =
        signToken("http://issuer.local", "fincore-local", Instant.now().plusSeconds(600));
    CallerIdentity id = verifier.verifyBearerHeader("Bearer " + valid);
    assertThat(id.sub()).isEqualTo("analyst-sub-1");
    assertThat(id.groups()).containsExactly("ANALYST");

    String expired =
        signToken("http://issuer.local", "fincore-local", Instant.now().minusSeconds(60));
    assertThatThrownBy(() -> verifier.verifyBearerHeader("Bearer " + expired))
        .isInstanceOf(DomainException.class)
        .satisfies(
            ex ->
                assertThat(((DomainException) ex).errorCode())
                    .isEqualTo(ErrorCode.UNAUTHENTICATED));

    String wrongAud = signToken("http://issuer.local", "wrong-aud", Instant.now().plusSeconds(600));
    assertThatThrownBy(() -> verifier.verifyBearerHeader("Bearer " + wrongAud))
        .isInstanceOf(DomainException.class);
  }

  private static String signToken(String iss, String aud, Instant exp) throws Exception {
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .subject("analyst-sub-1")
            .issuer(iss)
            .audience(aud)
            .claim("cognito:groups", List.of("ANALYST"))
            .expirationTime(Date.from(exp))
            .build();
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("kid-1")
                .type(JOSEObjectType.JWT)
                .build(),
            claims);
    jwt.sign(new RSASSASigner(rsaJwk));
    return jwt.serialize();
  }
}
