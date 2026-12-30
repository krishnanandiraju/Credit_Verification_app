package com.cvp.app.config;

import java.net.URI;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.authentication.JwtIssuerAuthenticationManagerResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Stateless OIDC resource server. One Keycloak realm per bank, listed in {@code cvp.security.realms};
 * tokens from any other issuer, or without the API audience, are rejected. The tenant resolver
 * additionally pins each tenant to its own issuer.
 */
@Configuration
@EnableMethodSecurity
@ConditionalOnWebApplication
public class SecurityConfig {

    /** The setup screen: static files and the bank's sign-in address. No data; every API call needs a token. */
    @Bean
    @Order(1)
    SecurityFilterChain setupScreen(HttpSecurity http, SecurityProperties props) throws Exception {
        String signIn = props.realms().stream().map(r -> origin(r.issuer())).distinct().collect(Collectors.joining(" "));
        http.securityMatcher("/setup/**")
                .csrf(c -> c.disable()) // GET only, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET, "/setup/**").permitAll().anyRequest().denyAll())
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; script-src 'self'; style-src 'self'; "
                                + "connect-src 'self' " + signIn + "; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hs -> hs.includeSubDomains(true).maxAgeInSeconds(31536000)));
        return http.build();
    }

    private static String origin(String url) {
        URI u = URI.create(url);
        return u.getScheme() + "://" + u.getRawAuthority();
    }

    /** Static borrower page. It holds no data; everything it shows comes from the token-protected API. */
    @Bean
    @Order(2)
    SecurityFilterChain borrowerPage(HttpSecurity http, SelfServiceProperties selfService) throws Exception {
        String connect = selfService.issuer() == null ? "" : " " + selfService.issuerOrigin();
        http.securityMatcher("/my-report", "/my-report/**")
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET).permitAll().anyRequest().denyAll())
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'"
                                + connect + "; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }

    @Bean
    SecurityFilterChain api(HttpSecurity http, SecurityProperties props) throws Exception {
        http.csrf(c -> c.disable()) // bearer tokens only, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .httpStrictTransportSecurity(hs -> hs.includeSubDomains(true).maxAgeInSeconds(31536000)));
        if (props.realms().isEmpty()) {
            // Single-issuer mode from spring.security.oauth2.resourceserver.jwt.* (tests, simple setups).
            http.oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter())));
        } else {
            Map<String, AuthenticationManager> managers = new HashMap<>();
            for (SecurityProperties.Realm realm : props.realms()) {
                NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(realm.jwkSetUri()).build();
                decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(realm.issuer()), audience(props.audience())));
                var provider = new JwtAuthenticationProvider(decoder);
                provider.setJwtAuthenticationConverter(jwtConverter());
                managers.put(realm.issuer(), provider::authenticate);
            }
            // Unknown issuer -> null manager -> 401.
            http.oauth2ResourceServer(o -> o.authenticationManagerResolver(new JwtIssuerAuthenticationManagerResolver(managers::get)));
        }
        return http.build();
    }

    static OAuth2TokenValidator<Jwt> audience(String aud) {
        return jwt -> jwt.getAudience() != null && jwt.getAudience().contains(aud)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "audience " + aud + " required", null));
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
