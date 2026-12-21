package com.javamodernizer.engine;

/**
 * A construct that a rule recognized but deliberately left unchanged because the
 * rewrite could not be proven behavior-preserving, or a non-blocking suggestion.
 *
 * @param rule     stable rule id
 * @param ruleName human readable rule name
 * @param line     1-based line in the original input (0 when not tied to a line)
 * @param message  explanation for the user
 */
public record WarningRecord(String rule, String ruleName, int line, String message) {
}
