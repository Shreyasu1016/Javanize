package com.javamodernizer.api;

import com.javamodernizer.api.dto.HealthResponse;
import com.javamodernizer.engine.RuleRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lightweight liveness endpoint for Render, Fly.io, Docker health checks and
 * uptime monitors. Actuator's {@code /actuator/health} is exposed as well.
 */
@RestController
public class HealthController {

    private final RuleRegistry ruleRegistry;
    private final String version;

    public HealthController(RuleRegistry ruleRegistry, @Value("${info.app.version:1.0.0}") String version) {
        this.ruleRegistry = ruleRegistry;
        this.version = version;
    }

    @GetMapping(value = "/health", produces = "application/json")
    public HealthResponse health() {
        return new HealthResponse("UP", "java-modernizer", version, ruleRegistry.rules().size(), System.currentTimeMillis());
    }
}
