package com.bynexlabs.datacollection;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/** The collectors' page works without a login. Everything not listed here is for the admin, including anything added later. */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http
                .authorizeHttpRequests(r -> r
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/assemblies", "/api/assemblies/{id}/members", "/api/submissions/{id}").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/submissions").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/submissions/{id}").permitAll()
                        .anyRequest().authenticated())
                .formLogin(login -> login
                        .loginProcessingUrl("/api/login")
                        .successHandler((request, response, who) -> answer(response, 200, "{\"status\":\"ok\"}"))
                        .failureHandler((request, response, e) -> answer(response, 401, "{\"error\":\"That username or password is not right.\"}")))
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .logoutSuccessHandler((request, response, who) -> answer(response, 200, "{\"status\":\"ok\"}")))
                .exceptionHandling(e -> e.authenticationEntryPoint(
                        (request, response, ex) -> answer(response, 401, "{\"error\":\"Log in as the admin first.\"}")))
                // Refused requests are not remembered, so only a login starts a session.
                .requestCache(cache -> cache.disable())
                // Uses the allowed origins in CorsConfig.
                .cors(Customizer.withDefaults())
                // Other sites can't act as the admin: the session cookie is SameSite=Strict, so browsers don't send it with their
                // requests, and changes that come from an address not in CorsConfig are refused.
                .csrf(csrf -> csrf.disable())
                .build();
    }

    private static void answer(HttpServletResponse response, int status, String json) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(json);
    }
}
