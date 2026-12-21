package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnnamedVariablesRuleTest {

    private static final String RULE = "unnamed-variables";

    @Test
    void replacesUnusedCatchForEachAndResources() {
        String source = """
                import java.io.Reader;
                import java.io.StringReader;

                class Demo {
                    void run(java.util.List<String> names) throws Exception {
                        for (String name : names) {
                            System.out.println("item");
                        }
                        try {
                            System.out.println(1);
                        } catch (IllegalStateException ex) {
                            System.out.println(2);
                        }
                        try (Reader reader = new StringReader("x")) {
                            System.out.println(3);
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 22, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (String _ : names)"), code);
        assertTrue(code.contains("catch (IllegalStateException _)"), code);
        assertTrue(code.contains("try (Reader _ = new StringReader(\"x\"))"), code);
        assertCompiles(code, 22);
    }

    @Test
    void replacesUnusedLocalVariables() {
        String source = """
                class Demo {
                    int run() {
                        String unused = "value";
                        int used = 1;
                        return used;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 22, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("String _ = \"value\";"), code);
        assertTrue(code.contains("int used = 1;"), code);
        assertCompiles(code, 22);
    }

    @Test
    void leavesUsedVariablesAlone() {
        String source = """
                class Demo {
                    void run(java.util.List<String> names) {
                        for (String name : names) {
                            System.out.println(name);
                        }
                        try {
                            System.out.println(1);
                        } catch (IllegalStateException ex) {
                            System.out.println(ex.getMessage());
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 22, source);
        assertFalse(outcome.convertedCode().contains("_"));
    }

    @Test
    void replacesUnusedTypedLambdaParameter() {
        String source = """
                import java.util.function.BiFunction;

                class Demo {
                    BiFunction<String, String, Integer> length() {
                        return (String a, String b) -> a.length();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 22, source);
        assertTrue(outcome.convertedCode().contains("(String a, String _) -> a.length()"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 22);
    }

    @Test
    void leavesUntypedLambdaParametersAlone() {
        String source = """
                import java.util.function.BiFunction;

                class Demo {
                    BiFunction<String, String, Integer> length() {
                        return (a, b) -> a.length();
                    }
                }
                """;
        assertUnchanged(RULE, 22, source);
    }

    @Test
    void replacesUnusedPatternVariables() {
        String source = """
                class Demo {
                    record Point(int x, int y) {
                    }

                    int describe(Object value) {
                        if (value instanceof String text) {
                            return 1;
                        }
                        if (value instanceof Point(int x, int y)) {
                            return x;
                        }
                        return switch (value) {
                            case Integer number -> 2;
                            default -> 0;
                        };
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 22, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("instanceof String _"), code);
        assertTrue(code.contains("Point(int x, int _)"), code);
        assertTrue(code.contains("case Integer _ ->"), code);
        assertCompiles(code, 22);
    }

    @Test
    void leavesPatternVariableAloneWhenItIsUsedLater() {
        String source = """
                class Demo {
                    int length(Object value) {
                        if (!(value instanceof String text)) {
                            return 0;
                        }
                        return text.length();
                    }
                }
                """;
        assertUnchanged(RULE, 22, source);
    }
}
