package com.javamodernizer.engine;

/**
 * A blocking error (parse failure, invalid input, limit exceeded, ...).
 *
 * @param message human readable message
 * @param line    1-based line, or {@code null} when not applicable
 * @param column  1-based column, or {@code null} when not applicable
 */
public record ConversionError(String message, Integer line, Integer column) {

    public static ConversionError of(String message) {
        return new ConversionError(message, null, null);
    }

    public static ConversionError at(String message, int line, int column) {
        return new ConversionError(message, line, column);
    }
}
