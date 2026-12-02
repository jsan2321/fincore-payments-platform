package com.fincore.payments.shared.security;

import com.fincore.payments.shared.domain.ErrorCode;
import com.fincore.payments.shared.web.ProblemDetailsFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/** Independent JWT validation + RBAC security filter chain (FR-PLT-003, NFR-SEC-001). */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ProblemDetailsFactory problemDetailsFactory,
      SecurityProperties securityProperties)
      throws Exception {
    OriginVerifyFilter originVerifyFilter =
        new OriginVerifyFilter(securityProperties.originVerifySecret(), problemDetailsFactory);

    return http.csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .addFilterBefore(originVerifyFilter, BearerTokenAuthenticationFilter.class)
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(
                        "/actuator/health/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/v3/api-docs/**",
                        "/v3/api-docs.yaml")
                    .permitAll()
                    .requestMatchers("/v1/**")
                    .authenticated()
                    .anyRequest()
                    .denyAll())
        .oauth2ResourceServer(
            oauth2 ->
                oauth2
                    .jwt(jwt -> jwt.jwtAuthenticationConverter(new JwtAuthConverter()))
                    .authenticationEntryPoint(
                        (req, res, ex) ->
                            problemDetailsFactory.writeToResponse(
                                res,
                                ErrorCode.UNAUTHENTICATED,
                                "Authentication is required.",
                                req.getRequestURI()))
                    .accessDeniedHandler(
                        (req, res, ex) ->
                            problemDetailsFactory.writeToResponse(
                                res,
                                ErrorCode.FORBIDDEN,
                                "Caller lacks required role.",
                                req.getRequestURI())))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(
                        (req, res, authEx) ->
                            problemDetailsFactory.writeToResponse(
                                res,
                                ErrorCode.UNAUTHENTICATED,
                                "Authentication is required.",
                                req.getRequestURI()))
                    .accessDeniedHandler(
                        (req, res, deniedEx) ->
                            problemDetailsFactory.writeToResponse(
                                res,
                                ErrorCode.FORBIDDEN,
                                "Caller lacks required role.",
                                req.getRequestURI())))
        .build();
  }

  @Bean
  @ConditionalOnMissingBean
  public JwtDecoder jwtDecoder(
      @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
      @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri,
      SecurityProperties securityProperties) {
    NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
    OAuth2TokenValidator<Jwt> validator =
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(issuerUri),
            new AudienceValidator(securityProperties.jwt().audience()));
    decoder.setJwtValidator(validator);
    return decoder;
  }
}
