package com.javamodernizer.service;

import com.javamodernizer.api.ApiException;
import com.javamodernizer.api.dto.ConvertRequest;
import com.javamodernizer.engine.ConversionError;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.engine.RuleRegistry;
import com.javamodernizer.engine.TransformationEngine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Validates {@code /convert} requests and delegates the actual rewriting to the
 * {@link TransformationEngine}.
 */
@Service
public class ConversionService {

    public static final List<Integer> SUPPORTED_VERSIONS = List.of(8, 11, 17, 21, 22, 23, 24, 25);

    private final TransformationEngine engine;
    private final int maxInputBytes;

    public ConversionService(TransformationEngine engine,
                             @Value("${app.conversion.max-input-bytes:102400}") int maxInputBytes) {
        this.engine = engine;
        this.maxInputBytes = maxInputBytes;
    }

    public ConversionOutcome convert(ConvertRequest request) {
        if (request == null) {
            throw badRequest("Request body is required.");
        }
        String code = request.getCode();
        if (code == null) {
            throw badRequest("Field 'code' is required and must contain Java source text.");
        }
        if (code.isBlank()) {
            throw badRequest("No Java code was provided.");
        }
        int byteLength = code.getBytes(StandardCharsets.UTF_8).length;
        if (byteLength > maxInputBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, ConversionError.of(
                    "Input is too large (" + byteLength + " bytes). The maximum supported input is "
                            + maxInputBytes + " bytes (100 KB)."));
        }
        Integer version = requireSupportedTargetVersion(request.getTargetVersion());
        Set<String> enabledRules = resolveRules(request.getEnabledRules());
        return engine.convert(code, version, enabledRules);
    }

    /**
     * Validates a target version and returns it. Shared with
     * {@code POST /convert-project} so both endpoints reject the same values
     * with the same message.
     */
    public Integer requireSupportedTargetVersion(Integer version) {
        if (version == null || !SUPPORTED_VERSIONS.contains(version)) {
            throw badRequest("Field 'targetVersion' is required and must be one of 8, 11, 17, 21, 22, 23, 24 or 25.");
        }
        return version;
    }

    /**
     * Resolves the requested rule ids against the registry. A null list means
     * every rule; unknown ids and null entries are rejected. Shared with
     * {@code POST /convert-project}.
     */
    public Set<String> resolveRules(List<String> requested) {
        RuleRegistry registry = engine.ruleRegistry();
        if (requested == null) {
            return new LinkedHashSet<>(registry.ids());
        }
        Set<String> enabled = new LinkedHashSet<>();
        Set<String> unknown = new TreeSet<>();
        for (String id : requested) {
            if (id == null) {
                throw badRequest("Field 'enabledRules' must not contain null entries.");
            }
            if (!registry.contains(id)) {
                unknown.add(id);
            } else {
                enabled.add(id);
            }
        }
        if (!unknown.isEmpty()) {
            throw badRequest("Unknown rule id(s): " + String.join(", ", unknown)
                    + ". Valid ids are: " + String.join(", ", registry.ids()) + ".");
        }
        return enabled;
    }

    private ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ConversionError.of(message));
    }

    /** All rule ids in execution order (used by tests and health reporting). */
    public List<String> ruleIds() {
        return new ArrayList<>(engine.ruleRegistry().ids());
    }
}
