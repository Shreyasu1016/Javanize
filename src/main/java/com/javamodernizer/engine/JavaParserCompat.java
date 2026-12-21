package com.javamodernizer.engine;

import com.github.javaparser.JavaToken;
import com.github.javaparser.ast.expr.InstanceOfExpr;
import com.github.javaparser.ast.observer.ObservableProperty;
import com.github.javaparser.printer.ConcreteSyntaxModel;
import com.github.javaparser.printer.concretesyntaxmodel.CsmConditional;
import com.github.javaparser.printer.concretesyntaxmodel.CsmElement;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * Workaround for a defect in JavaParser 3.29.0's lexical-preserving printer.
 * <p>
 * {@code ConcreteSyntaxModel} describes {@code InstanceOfExpr} as
 * {@code expression instanceof type} and omits the {@code pattern} child, so the
 * {@code LexicalPreservingPrinter} silently drops pattern variables from any
 * {@code InstanceOfExpr} whose pattern was added or changed (for example
 * {@code obj instanceof String s}). The default pretty printer is not affected.
 * <p>
 * The rule 10 (pattern matching for instanceof) rewrite depends on LPP printing
 * pattern variables correctly, so this class replaces the CSM entry for
 * {@code InstanceOfExpr} with one that prints the pattern when present and the
 * plain type otherwise. It runs once during {@code TransformationEngine} class
 * initialization, before any printing happens, and the map is never mutated
 * afterwards.
 */
final class JavaParserCompat {

    static {
        install();
    }

    private JavaParserCompat() {
    }

    /** Triggers class initialization; the actual work happens in the static block. */
    static void ensureInstalled() {
        // no-op
    }

    @SuppressWarnings("unchecked")
    private static void install() {
        try {
            Field field = ConcreteSyntaxModel.class.getDeclaredField("concreteSyntaxModelByClass");
            field.setAccessible(true);
            Map<Class<?>, CsmElement> model = (Map<Class<?>, CsmElement>) field.get(null);
            CsmElement instanceOf = CsmElement.sequence(
                    CsmElement.comment(),
                    CsmElement.child(ObservableProperty.EXPRESSION),
                    CsmElement.space(),
                    CsmElement.token(JavaToken.Kind.INSTANCEOF.getKind()),
                    CsmElement.space(),
                    CsmElement.conditional(ObservableProperty.PATTERN, CsmConditional.Condition.IS_PRESENT,
                            CsmElement.child(ObservableProperty.PATTERN),
                            CsmElement.child(ObservableProperty.TYPE)));
            model.put(InstanceOfExpr.class, instanceOf);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            throw new IllegalStateException(
                    "JavaParser LPP compatibility fix for pattern-matching instanceof could not be installed", ex);
        }
    }
}
