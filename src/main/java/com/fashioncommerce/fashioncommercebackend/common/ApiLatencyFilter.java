package com.fashioncommerce.fashioncommercebackend.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

/** Measures the complete API request, including authentication. Never logs query/body/headers. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ApiLatencyFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(ApiLatencyFilter.class);
    private final long thresholdMs;
    public ApiLatencyFilter(@Value("${performance.slow-api-threshold-ms:1000}") long thresholdMs) {
        this.thresholdMs = thresholdMs;
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                               FilterChain chain) throws ServletException, IOException {
        long started = System.nanoTime();
        try { chain.doFilter(request, response); }
        finally {
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            if (request.getRequestURI().startsWith("/api/") && elapsedMs >= thresholdMs) {
                log.info("Slow API method={} path={} status={} durationMs={}", request.getMethod(),
                        request.getRequestURI(), response.getStatus(), elapsedMs);
            }
        }
    }
}
