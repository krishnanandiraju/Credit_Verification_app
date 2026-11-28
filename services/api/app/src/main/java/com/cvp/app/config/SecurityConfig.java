package com.cvp.app.config;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Stateless OIDC resource server. One Keycloak realm per bank: list each realm's issuer in
 * {@code cvp.security.trusted-issuers}; tokens from any other issuer are rejected. The tenant
 * resolver additionally pins each tenant to its own issuer.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, @Value("${cvp.security.trusted-issuers:}") List<String> trustedIssuers) throws Exception {
        http.csrf(c -> c.disable()) // bearer tokens only, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hs -> hs.includeSubDomains(true).maxAgeInSeconds(31536000)));
        List<String> issuers = trustedIssuers.stream().filter(s -> !s.isBlank()).toList();
        if (issuers.isEmpty()) {
            http.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter())));
        } else {
            Map<String, AuthenticationManager> managers = new ConcurrentHashMap<>();
            var resolver = new JwtIssuerAuthenticationManagerResolver(issuer -> {
                if (!issuers.contains(issuer)) return null;
                return managers.computeIfAbsent(issuer, iss -> {
                    var provider = new JwtAuthenticationProvider(JwtDecoders.fromIssuerLocation(iss));
                    provider.setJwtAuthenticationConverter(jwtConverter());
                    return provider::authenticate;
                });
            });
            http.oauth2ResourceServer(o -> o.authenticationManagerResolver(resolver));
        }
        return http.build();
    }

    static JwtAuthenticationConverter jwtConverter() {
        JwtAuthenticationConverter c = new JwtAuthenticationConverter();
        c.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<String> roles = jwt.getClaimAsStringList("roles");
            Collection<GrantedAuthority> out = roles == null ? List.of()
                    : roles.stream().map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList();
            return out;
        });
        c.setPrincipalClaimName("sub");
        return c;
    }
}
