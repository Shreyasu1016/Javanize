package com.javamodernizer.engine;

import java.util.List;

/**
 * Result of running the transformation engine on one source file.
 */
public record ConversionOutcome(String convertedCode,
                                List<ChangeRecord> changes,
                                List<WarningRecord> warnings,
                                List<ConversionError> errors) {

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    public static ConversionOutcome failure(List<ConversionError> errors) {
        return new ConversionOutcome("", List.of(), List.of(), List.copyOf(errors));
    }
}
