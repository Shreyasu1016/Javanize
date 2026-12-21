package com.javamodernizer.rules;

import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.javamodernizer.engine.Rule;
import com.javamodernizer.engine.RuleContext;

import java.util.HashSet;
import java.util.Set;

/**
 * Rule (suggestion only) - detects {@code ThreadLocal} /
 * {@code InheritableThreadLocal} usage and points at {@code java.lang.ScopedValue}
 * (JEP 506, final in Java 25), which gives immutable, automatically bounded
 * context instead of a mutable per-thread map.
 * <p>
 * The rule never rewrites code: the lifetimes and mutation patterns of
 * {@code ThreadLocal} state must be migrated by hand.
 */
public class ScopedValueRule implements Rule {

    @Override
    public String id() {
        return "scoped-value";
    }

    @Override
    public String name() {
        return "ThreadLocal → ScopedValue (suggestion)";
    }

    @Override
    public int order() {
        return 200;
    }

    @Override
    public int minVersion() {
        return 25;
    }

    @Override
    public String description() {
        return "Detects ThreadLocal usage and suggests java.lang.ScopedValue (JEP 506, Java 25); never rewrites code.";
    }

    @Override
    public void apply(RuleContext context) {
        CompilationUnit cu = context.compilationUnit();
        Set<Integer> warnedLines = new HashSet<>();
        for (ClassOrInterfaceType type : cu.findAll(ClassOrInterfaceType.class)) {
            String name = type.getNameAsString();
            if (!name.equals("ThreadLocal") && !name.equals("InheritableThreadLocal")) {
                continue;
            }
            if (warnedLines.add(RuleContext.lineOf(type))) {
                context.warn(type, "'" + name + "' is used here; consider java.lang.ScopedValue for immutable, "
                        + "bounded context (suggestion only - left unchanged).");
            }
        }
        for (MethodCallExpr call : cu.findAll(MethodCallExpr.class)) {
            if (call.getScope().isPresent() && call.getScope().get() instanceof NameExpr scope
                    && scope.getNameAsString().equals("ThreadLocal")
                    && warnedLines.add(RuleContext.lineOf(call))) {
                context.warn(call, "'ThreadLocal' is used here; consider java.lang.ScopedValue for immutable, "
                        + "bounded context (suggestion only - left unchanged).");
            }
        }
    }
}
