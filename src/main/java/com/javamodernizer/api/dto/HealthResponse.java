package com.javamodernizer.api.dto;

/**
 * Response body for {@code GET /health}.
 */
public record HealthResponse(String status, String application, String version, int rules, long timestamp) {
}
