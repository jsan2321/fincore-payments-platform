package com.fincore.payments.integration;

import com.fincore.payments.shared.security.AudienceValidator;
import com.fincore.payments.shared.security.SecurityProperties;
import com.fincore.payments.transfers.application.PostPostingHook;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AbstractPostgresIntegrationTest.TestSecurityAndHooksConfig.class)
public abstract class AbstractPostgresIntegrationTest {

  static final KeyPair RSA_KEY_PAIR = generateRsaKeyPair();
  static final String TEST_ISSUER = "http://test-issuer";
  static final String TEST_AUDIENCE = "fincore-test";
  static final AtomicReference<Consumer<UUID>> FAULT_HOOK = new AtomicReference<>();

  @ServiceConnection
  protected static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer("postgres:16-alpine")
          .withDatabaseName("fincore")
          .withUsername("payments_app")
          .withPassword("localdev");

  static {
    POSTGRES.start();
  }

  @LocalServerPort protected int port;

  @DynamicPropertySource
  static void configureProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl() + "&currentSchema=payments");
    registry.add("fincore.security.jwt.audience", () -> TEST_AUDIENCE);
    registry.add("fincore.outbox.enabled", () -> "false");
    registry.add("spring.datasource.hikari.maximum-pool-size", () -> "30");
  }

  protected static String mintToken(String sub, String group) {
    return mintToken(sub, group, Instant.now().plusSeconds(3600));
  }

  protected static String mintToken(String sub, String group, Instant expiresAt) {
    try {
      Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
      long iat = Instant.now().minusSeconds(60).getEpochSecond();
      long exp = expiresAt.getEpochSecond();
      String header =
          b64.encodeToString(
              "{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
      String payloadJson =
          "{\"sub\":\""
              + sub
              + "\",\"iss\":\""
              + TEST_ISSUER
              + "\",\"aud\":\""
              + TEST_AUDIENCE
              + "\",\"cognito:groups\":[\""
              + group
              + "\"],\"iat\":"
              + iat
              + ",\"exp\":"
              + exp
              + "}";
      String payload = b64.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
      String signingInput = header + "." + payload;
      Signature sig = Signature.getInstance("SHA256withRSA");
      sig.initSign(RSA_KEY_PAIR.getPrivate());
      sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
      return signingInput + "." + b64.encodeToString(sig.sign());
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static KeyPair generateRsaKeyPair() {
    try {
      KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
      gen.initialize(2048);
      return gen.generateKeyPair();
    } catch (Exception ex) {
      throw new IllegalStateException(ex);
    }
  }

  @TestConfiguration
  public static class TestSecurityAndHooksConfig {

    @Bean
    @Primary
    public JwtDecoder testJwtDecoder(SecurityProperties securityProperties) {
      NimbusJwtDecoder decoder =
          NimbusJwtDecoder.withPublicKey((RSAPublicKey) RSA_KEY_PAIR.getPublic()).build();
      OAuth2TokenValidator<Jwt> validator =
          new DelegatingOAuth2TokenValidator<>(
              JwtValidators.createDefaultWithIssuer(TEST_ISSUER),
              new AudienceValidator(securityProperties.jwt().audience()));
      decoder.setJwtValidator(validator);
      return decoder;
    }

    @Bean
    @Primary
    public PostPostingHook testPostPostingHook() {
      return transferId -> {
        Consumer<UUID> hook = FAULT_HOOK.get();
        if (hook != null) {
          hook.accept(transferId);
        }
      };
    }
  }
}
