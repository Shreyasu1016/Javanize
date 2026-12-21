package com.javamodernizer.engine;

/**
 * A deterministic AST transformation rule.
 * <p>
 * Implementations must only rewrite code when the rewrite is provably
 * behavior-preserving; otherwise they report a warning and leave the AST alone.
 */
public interface Rule {

    /** Stable identifier used by the API and the UI. */
    String id();

    /** Human readable name shown in the UI and in change reports. */
    String name();

    /** Execution order (ascending). Lower runs first. */
    int order();

    /** Minimum target Java version required by the rule (8, 9, 10, 14, 15, 16, ...). */
    int minVersion();

    /** Short description shown as a tooltip in the UI. */
    String description();

    /** Applies the rule to the compilation unit held by {@code context}. */
    void apply(RuleContext context);
}
