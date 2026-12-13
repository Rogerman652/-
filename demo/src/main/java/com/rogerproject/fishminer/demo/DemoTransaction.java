package com.rogerproject.fishminer.demo;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/** Publish a success response only after committing the complete local save. */
final class DemoTransaction extends OncePerRequestFilter {
    private final DemoStore store;
    DemoTransaction(DemoStore store) { this.store = store; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws IOException, ServletException {
        var buffered = new ContentCachingResponseWrapper(response);
        synchronized (store) {
            store.begin();
            boolean complete = false;
            try {
                chain.doFilter(request, buffered);
                complete = buffered.getStatus() < 500;
            } finally {
                store.finish(complete);
            }
        }
        buffered.copyBodyToResponse();
    }
}
