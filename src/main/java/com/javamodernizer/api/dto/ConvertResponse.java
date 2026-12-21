package com.javamodernizer.api.dto;

import com.javamodernizer.engine.ChangeRecord;
import com.javamodernizer.engine.ConversionError;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.engine.WarningRecord;

import java.util.List;

/**
 * Response body for {@code POST /convert}. The same shape is used for error
 * responses, with {@code convertedCode} empty and {@code errors} populated.
 */
public record ConvertResponse(String convertedCode,
                              List<ChangeRecord> changes,
                              List<WarningRecord> warnings,
                              List<ConversionError> errors) {

    public static ConvertResponse from(ConversionOutcome outcome) {
        return new ConvertResponse(outcome.convertedCode(), outcome.changes(), outcome.warnings(), outcome.errors());
    }

    public static ConvertResponse failure(ConversionError error) {
        return new ConvertResponse("", List.of(), List.of(), List.of(error));
    }

    public static ConvertResponse failure(List<ConversionError> errors) {
        return new ConvertResponse("", List.of(), List.of(), List.copyOf(errors));
    }
}
