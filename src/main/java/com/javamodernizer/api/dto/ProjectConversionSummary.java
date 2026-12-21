package com.javamodernizer.api.dto;

import java.util.List;

/**
 * Aggregate counters for a {@code POST /convert-project} response.
 *
 * @param fileCount           number of files submitted
 * @param convertedFileCount  files converted without errors
 * @param failedFileCount     files with at least one error (parse failure, blank code, ...)
 * @param totalChanges        sum of all change records
 * @param totalWarnings       sum of all warning records
 * @param totalErrors         sum of all error records
 */
public record ProjectConversionSummary(int fileCount,
                                       int convertedFileCount,
                                       int failedFileCount,
                                       int totalChanges,
                                       int totalWarnings,
                                       int totalErrors) {

    public static ProjectConversionSummary from(List<ProjectFileResult> files) {
        int converted = 0;
        int changes = 0;
        int warnings = 0;
        int errors = 0;
        for (ProjectFileResult file : files) {
            if (file.errors().isEmpty()) {
                converted++;
            }
            changes += file.changes().size();
            warnings += file.warnings().size();
            errors += file.errors().size();
        }
        return new ProjectConversionSummary(files.size(), converted, files.size() - converted, changes, warnings, errors);
    }
}
