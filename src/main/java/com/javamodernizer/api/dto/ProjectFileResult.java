package com.javamodernizer.api.dto;

import com.javamodernizer.engine.ChangeRecord;
import com.javamodernizer.engine.ConversionError;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.engine.WarningRecord;

import java.util.List;

/**
 * Conversion result for one file of a {@code POST /convert-project} request.
 * <p>
 * A file that cannot be parsed or converted has an empty {@code convertedCode}
 * and a populated {@code errors} list; the other files are still converted.
 *
 * @param path          the path exactly as submitted
 * @param convertedCode converted source, or {@code ""} when {@code errors} is non-empty
 * @param changes       successful rewrites
 * @param warnings      constructs left unchanged or suggestions
 * @param errors        blocking errors for this file only
 */
public record ProjectFileResult(String path,
                                String convertedCode,
                                List<ChangeRecord> changes,
                                List<WarningRecord> warnings,
                                List<ConversionError> errors) {

    public static ProjectFileResult from(String path, ConversionOutcome outcome) {
        return new ProjectFileResult(path, outcome.convertedCode(), outcome.changes(), outcome.warnings(), outcome.errors());
    }

    public static ProjectFileResult failure(String path, ConversionError error) {
        return new ProjectFileResult(path, "", List.of(), List.of(), List.of(error));
    }
}
