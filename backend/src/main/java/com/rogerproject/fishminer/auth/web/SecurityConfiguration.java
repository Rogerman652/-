package com.rogerproject.fishminer.auth.web;

import com.rogerproject.fishminer.auth.application.AccountService;
import com.rogerproject.fishminer.auth.domain.Tokens;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
public class SecurityConfiguration {
    @Bean
    PasswordEncoder passwords() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, AccountService accounts, Tokens tokens,
            @Value("${PUBLIC_ORIGIN}") String origin,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
        if (!(origin.startsWith("http://") || origin.startsWith("https://")) || origin.endsWith("/")) {
            throw new IllegalStateException("PUBLIC_ORIGIN 需包含协议和主机，末尾不带斜线");
        }
        // 以数据库会话派生的 CSRF 值替换默认 HttpSession 机制，避免维护两套会话。
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(c -> c.disable()).logout(l -> l.disable())
                .csrf(c -> c.disable())
                .addFilterAt(new SessionFilter(accounts, tokens, origin, resolver), CsrfFilter.class)
                .authorizeHttpRequests(a -> a.requestMatchers("/api/auth/**", "/api/v3/api-docs/**",
                        "/api/swagger-ui/**", "/api/swagger-ui.html", "/error").permitAll()
                        .anyRequest().authenticated()).build();
    }
}
