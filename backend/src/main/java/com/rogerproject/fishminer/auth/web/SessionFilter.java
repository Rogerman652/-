package com.rogerproject.fishminer.auth.web;

import com.rogerproject.fishminer.auth.application.AccountService;
import com.rogerproject.fishminer.auth.domain.Tokens;
import com.rogerproject.fishminer.common.web.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.HandlerMapping;

final class SessionFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(SessionFilter.class);
    private static final Set<String> ANONYMOUS = Set.of("/api/auth/register", "/api/auth/login", "/api/auth/recover");
    private static final String COOKIE = "FM_SESSION";
    static final String SESSION = "fishminerSession";
    static final String HASH = "fishminerTokenHash";
    private final AccountService service;
    private final Tokens tokens;
    private final String origin;
    private final HandlerExceptionResolver errors;

    SessionFilter(AccountService service, Tokens tokens, String origin, HandlerExceptionResolver errors) {
        this.service = service;
        this.tokens = tokens;
        this.origin = origin;
        this.errors = errors;
    }

    static void cookie(HttpServletResponse response, String token, boolean secure) {
        var cookie = ResponseCookie.from(COOKIE, token).httpOnly(true).sameSite("Lax")
                .path("/api").secure(secure);
        if (token.isEmpty()) cookie.maxAge(0);
        response.addHeader("Set-Cookie", cookie.build().toString());
    }

    private String extractToken(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (COOKIE.equals(cookie.getName()) && cookie.getValue().matches("[a-zA-Z0-9_-]{43}")) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !path.startsWith("/api/") || path.startsWith("/api/v3/api-docs")
                || path.startsWith("/api/swagger-ui");
    }

    private void check(HttpServletRequest request, HttpServletResponse response) {
        String path = request.getRequestURI();
        String token = extractToken(request);
        boolean post = "POST".equals(request.getMethod());
        boolean fetch = "/api/auth/session".equals(path) && "GET".equals(request.getMethod());
        if (post && (!origin.equals(request.getHeader("Origin")) || token == null
                || !tokens.matches(token, request.getHeader("X-CSRF-Token")))) {
            throw new ApiException(403, "CSRF_INVALID", "页面凭据已失效，请刷新会话");
        }
        if ((post || fetch || path.equals("/api/characters/me")) && request.getQueryString() != null) {
            throw ApiException.invalid("request", "此接口不接受查询参数");
        }
        var session = service.lookup(token);
        if (session == null) {
            if (!fetch) throw ApiException.unauthenticated();
            var grant = service.anonymous();
            cookie(response, grant.token(), origin.startsWith("https://"));
            request.setAttribute(SESSION, grant.session());
            return;
        }

        boolean signedIn = session.playerId() != null;
        if (!fetch && !signedIn && !ANONYMOUS.contains(path)) throw ApiException.unauthenticated();
        if (signedIn && ANONYMOUS.contains(path)) {
            throw new ApiException(409, "ALREADY_SIGNED_IN", "请先退出当前账号");
        }
        if (signedIn) {
            var authentication = UsernamePasswordAuthenticationToken.authenticated(
                    UUID.fromString(session.playerId()), null, List.of());
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }
        request.setAttribute(HASH, Tokens.hash(token));
        request.setAttribute(SESSION, new AccountService.Session(signedIn, session.account(),
                tokens.csrf(token), session.expiresAt().toEpochMilli()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        long start = System.nanoTime();
        response.setHeader("Cache-Control", "no-store");
        try {
            try {
                check(request, response);
            } catch (RuntimeException error) {
                if (errors.resolveException(request, response, null, error) == null) throw error;
                return;
            }
            chain.doFilter(request, response);
        } finally {
            LOG.info("traceId={} route={} code={} status={} durationMs={}",
                    request.getAttribute("traceId"), request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE),
                    request.getAttribute("businessCode"), response.getStatus(), (System.nanoTime() - start) / 1_000_000L);
        }
    }
}
