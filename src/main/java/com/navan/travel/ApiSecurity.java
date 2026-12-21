package com.navan.travel;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.web.SecurityFilterChain;

import java.security.MessageDigest;
import java.util.Map;

import static java.nio.charset.StandardCharsets.US_ASCII;

@Configuration
class ApiSecurity {
    @Bean
    SecurityFilterChain api(HttpSecurity http, @Value("${API_READ_TOKEN}") String readToken,
                            @Value("${API_WRITE_TOKEN}") String writeToken) throws Exception {
        if (!readToken.matches("[a-f0-9]{64}") || !writeToken.matches("[a-f0-9]{64}")
                || readToken.equals(writeToken)) {
            throw new IllegalStateException("Configure two distinct API tokens with openssl rand -hex 32");
        }
        byte[] reader = readToken.getBytes(US_ASCII);
        byte[] writer = writeToken.getBytes(US_ASCII);
        String[] resources = {"/transactions", "/transactions/**", "/invoices", "/invoices/**"};
        return http
                // Clients supply an explicit bearer header. No cookies or session credentials are accepted.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/health").permitAll()
                        .requestMatchers(HttpMethod.GET, resources).hasAuthority("read")
                        .requestMatchers(HttpMethod.POST, resources).hasAuthority("write")
                        .requestMatchers(HttpMethod.PATCH, resources).hasAuthority("write")
                        .requestMatchers(HttpMethod.DELETE, resources).hasAuthority("write")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(server -> server.opaqueToken(opaque -> opaque.introspector(token -> {
                    byte[] supplied = token.getBytes(US_ASCII);
                    if (MessageDigest.isEqual(writer, supplied)) return principal("writer", "read", "write");
                    if (MessageDigest.isEqual(reader, supplied)) return principal("reader", "read");
                    throw new BadOpaqueTokenException("Invalid API token");
                })))
                .build();
    }

    private OAuth2AuthenticatedPrincipal principal(String name, String... permissions) {
        return new DefaultOAuth2AuthenticatedPrincipal(name, Map.of("sub", name),
                AuthorityUtils.createAuthorityList(permissions));
    }
}
