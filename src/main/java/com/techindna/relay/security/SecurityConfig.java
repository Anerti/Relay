package com.techindna.relay.security;

import com.techindna.relay.exception.ErrorBody;
import com.techindna.relay.security.jwt.JwtAuthenticationFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, JwtAuthenticationFilter jwtAuthFilter) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth ->
                        auth.requestMatchers(HttpMethod.GET, "/syn")
                                .permitAll()
                                .requestMatchers("/auth/register")
                                .permitAll()
                                .requestMatchers("/auth/login")
                                .permitAll()
                                .requestMatchers("/auth/unlock")
                                .permitAll()
                                .requestMatchers("/auth/resend-link")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/auth/verify/*")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/fonts/*")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/auth/mfa/confirm/register/*")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/auth/mfa/confirm/login/*")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/auth/mfa/confirm/unlock/*")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.POST, "/auth/mfa/confirm/change-email/*")
                                .permitAll()
                                .dispatcherTypeMatchers(DispatcherType.ERROR)
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/auth/change-password")
                                .authenticated()
                                .requestMatchers(HttpMethod.POST, "/auth/change-email")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.PATCH, "/users/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.DELETE, "/users/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users/*/hosts")
                                .authenticated()
                                .requestMatchers(HttpMethod.PATCH, "/users/*/hosts/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users/*/hosts/*/logs")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users/*/hosts/*/logs/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/users/*/messages/users/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.POST, "/messages/users/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.POST, "/messages/*/ai-reply")
                                .authenticated()
                                .requestMatchers(HttpMethod.DELETE, "/messages/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.POST, "/conversations")
                                .authenticated()
                                .requestMatchers(HttpMethod.POST, "/conversations/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.PATCH, "/conversations/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.DELETE, "/conversations/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.DELETE, "/conversations/*/messages/*")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/conversations")
                                .authenticated()
                                .requestMatchers(HttpMethod.GET, "/conversations/*")
                                .authenticated()
                                .requestMatchers("/mcp")
                                .authenticated()
                                .anyRequest()
                                .denyAll())
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(exceptions ->
                        exceptions
                                .authenticationEntryPoint((request, response, authException) ->
                                        ErrorBody.send(
                                                response,
                                                HttpStatus.UNAUTHORIZED,
                                                "Authentication required."))
                                .accessDeniedHandler((request, response, accessDeniedException) ->
                                        ErrorBody.send(
                                                response,
                                                HttpStatus.FORBIDDEN,
                                                "Insufficient privileges.")));

        return http.build();
    }
}
