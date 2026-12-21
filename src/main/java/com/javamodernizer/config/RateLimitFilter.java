package com.javamodernizer.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.javamodernizer.api.dto.ConvertResponse;
import com.javamodernizer.engine.ConversionError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory, per-IP fixed-window rate limiter for the JSON conversion
 * endpoints ({@code POST /convert} and {@code POST /convert-project}).
 * <p>
 * No external store is needed: counters live in this JVM, which matches the
 * single-instance deployment model. Behind a reverse proxy (Render, Fly.io,
 * nginx) the client IP is read from the first {@code X-Forwarded-For} entry when
 * {@code app.rate-limit.trust-forwarded-headers} is enabled.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final int CLEANUP_THRESHOLD = 5_000;

    private final boolean enabled;
    private final int capacity;
    private final long windowMillis;
    private final boolean trustForwardedHeaders;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(@Value("${app.rate-limit.enabled:true}") boolean enabled,
                           @Value("${app.rate-limit.capacity:30}") int capacity,
                           @Value("${app.rate-limit.window-seconds:60}") long windowSeconds,
                           @Value("${app.rate-limit.trust-forwarded-headers:true}") boolean trustForwardedHeaders,
                           ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.capacity = Math.max(1, capacity);
        this.windowMillis = Math.max(1, windowSeconds) * 1000L;
        this.trustForwardedHeaders = trustForwardedHeaders;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!enabled) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !("POST".equalsIgnoreCase(request.getMethod())
                && ("/convert".equals(path) || "/convert-project".equals(path)));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        long now = System.currentTimeMillis();
        cleanupIfNeeded(now);
        String clientKey = clientIp(request);
        Window window = windows.computeIfAbsent(clientKey, key -> new Window(now));

        boolean allowed;
        int remaining;
        long retryAfterSeconds;
        synchronized (window) {
            if (now - window.start >= windowMillis) {
                window.start = now;
                window.count = 0;
            }
            if (window.count < capacity) {
                window.count++;
                allowed = true;
                remaining = capacity - window.count;
                retryAfterSeconds = 0;
            } else {
                allowed = false;
                remaining = 0;
                retryAfterSeconds = Math.max(1, (window.start + windowMillis - now + 999) / 1000);
            }
        }

        response.setHeader("X-RateLimit-Limit", String.valueOf(capacity));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
        if (!allowed) {
            response.setStatus(429);
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            ConvertResponse body = ConvertResponse.failure(ConversionError.of(
                    "Rate limit exceeded: at most " + capacity + " conversions per "
                            + (windowMillis / 1000) + " seconds per client. Retry in " + retryAfterSeconds + " seconds."));
            response.getOutputStream().write(objectMapper.writeValueAsBytes(body));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private String clientIp(HttpServletRequest request) {
        if (trustForwardedHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",")[0].trim();
                if (!first.isEmpty()) {
                    return first;
                }
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null ? "unknown" : remote;
    }

    private void cleanupIfNeeded(long now) {
        if (windows.size() < CLEANUP_THRESHOLD) {
            return;
        }
        windows.entrySet().removeIf(entry -> {
            Window w = entry.getValue();
            synchronized (w) {
                return now - w.start >= windowMillis;
            }
        });
    }

    private static final class Window {
        private long start;
        private int count;

        private Window(long start) {
            this.start = start;
        }
    }
}
