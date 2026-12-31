package com.bynexlabs.datacollection;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/** The collectors' page works without a login. Everything not listed here is for the admin, including anything added later. */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        // Answers in the same shape as every other error, and without the header that opens the browser's own login box.
        AuthenticationEntryPoint refuse = (request, response, e) -> {
            response.setStatus(401);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Log in as the admin first.\"}");
        };
        return http
                .authorizeHttpRequests(r -> r
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/assemblies", "/api/assemblies/{id}/members", "/api/submissions/{id}").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/submissions").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/submissions/{id}").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(refuse))
                .exceptionHandling(e -> e.authenticationEntryPoint(refuse))
                // Uses the allowed origins in CorsConfig.
                .cors(Customizer.withDefaults())
                // The login goes with each request and never in a cookie, so other sites can't make use of it.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .build();
    }
}
