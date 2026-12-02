package com.fincore.payments.shared.security;

import java.util.Collection;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Maps {@code cognito:groups} JWT claim entries into Spring Security {@code ROLE_*} authorities.
 */
public class JwtAuthConverter implements Converter<Jwt, AbstractAuthenticationToken> {

  @Override
  public AbstractAuthenticationToken convert(Jwt jwt) {
    List<String> groups = jwt.getClaimAsStringList("cognito:groups");
    Collection<GrantedAuthority> authorities =
        groups == null
            ? List.of()
            : groups.stream()
                .map(group -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + group))
                .toList();
    return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
  }
}
