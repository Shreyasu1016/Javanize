package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VarLocalRuleTest {

    private static final String RULE = "var-local";

    @Test
    void usesVarForObviousLocalInitializers() {
        String source = """
                class Demo {
                    void run() {
                        String greeting = "hi";
                        int count = 42;
                        final double ratio = 1.5;
                        StringBuilder sb = new StringBuilder("x");
                        boolean ready = true;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 11, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("var greeting = \"hi\";"), code);
        assertTrue(code.contains("var count = 42;"), code);
        assertTrue(code.contains("final var ratio = 1.5;"), code);
        assertTrue(code.contains("var sb = new StringBuilder(\"x\");"), code);
        assertTrue(code.contains("var ready = true;"), code);
        assertEquals(5, outcome.changes().size());
        assertCompiles(code, 11);
    }

    @Test
    void usesVarForArraysAndStringConcatenation() {
        String source = """
                class Demo {
                    void run() {
                        int[] values = new int[3];
                        long total = 10L;
                        String label = "a" + "b";
                        char letter = 'x';
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 11, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("var values = new int[3];"), code);
        assertTrue(code.contains("var total = 10L;"), code);
        assertTrue(code.contains("var label = \"a\" + \"b\";"), code);
        assertTrue(code.contains("var letter = 'x';"), code);
        assertCompiles(code, 11);
    }

    @Test
    void leavesDiamondAndInterfaceTypedDeclarationsAlone() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    void run() {
                        List<String> names = new ArrayList<>();
                        List<String> linked = new java.util.LinkedList<String>();
                        Object anything = new ArrayList<String>();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertFalse(outcome.convertedCode().contains("var "));
    }

    @Test
    void leavesWideningConversionsAlone() {
        String source = """
                class Demo {
                    void run() {
                        long widened = 10;
                        double precise = 1.5f;
                        Number number = 5;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertFalse(outcome.convertedCode().contains("var "));
    }

    @Test
    void ignoresFieldsAndMultipleDeclarators() {
        String source = """
                class Demo {
                    private int count = 0;
                    private final String name = "x";

                    void run() {
                        int a = 1, b = 2;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("private int count = 0;"));
        assertTrue(outcome.convertedCode().contains("private final String name = \"x\";"));
        assertTrue(outcome.convertedCode().contains("int a = 1, b = 2;"));
    }

    @Test
    void usesVarForForEachVariables() {
        String source = """
                import java.util.List;

                class Demo {
                    void print(List<String> names) {
                        for (String name : names) {
                            System.out.println(name);
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("for (var name : names)"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 11);
    }

    @Test
    void ruleIsNotAppliedBelowJava10() {
        String source = "class Demo {\n    void run() {\n        int count = 42;\n    }\n}\n";
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.changes().isEmpty());
        assertTrue(outcome.convertedCode().contains("int count = 42;"));
    }
}
