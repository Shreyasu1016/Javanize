package com.javamodernizer.engine;

/**
 * One successful, behavior-preserving rewrite reported by a rule.
 *
 * @param rule        stable rule id (e.g. {@code anonymous-to-lambda})
 * @param ruleName    human readable rule name
 * @param line        1-based line in the original input where the construct started
 * @param description what was changed
 */
public record ChangeRecord(String rule, String ruleName, int line, String description) {
}
