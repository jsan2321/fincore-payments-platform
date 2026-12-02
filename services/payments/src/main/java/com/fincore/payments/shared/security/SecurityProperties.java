package com.fincore.payments.shared.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fincore.security")
public record SecurityProperties(Jwt jwt, String originVerifySecret) {
  public record Jwt(String audience) {}
}
