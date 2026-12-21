package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static com.javamodernizer.support.RuleTestSupport.invokeNoArgMethod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StringJoinFormattedRuleTest {

    private static final String RULE = "string-join-formatted";

    @Test
    void convertsSeparatorConcatenationToStringJoinOnJava8() {
        String source = """
                class Demo {
                    String csv(String a, String b, String c) {
                        return a + ", " + b + ", " + c;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("return String.join(\", \", a, b, c);"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void convertsLiteralLedConcatenationToFormattedOnJava17() {
        String source = """
                class Demo {
                    String greet(String name, int age) {
                        return "Hello " + name + ", you are " + age;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        assertTrue(outcome.convertedCode().contains("return \"Hello %s, you are %s\".formatted(name, age);"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 17);
    }

    @Test
    void leavesFormattedRewriteDisabledBeforeJava15() {
        String source = """
                class Demo {
                    String greet(String name, int age) {
                        return "Hello " + name + ", you are " + age;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertFalse(outcome.convertedCode().contains("formatted"));
    }

    @Test
    void convertsStringFormatToFormattedOnJava17() {
        String source = """
                class Demo {
                    String oldFormat(String name, int age) {
                        return String.format("Hello %s, age %d", name, age);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        assertTrue(outcome.convertedCode().contains("return \"Hello %s, age %d\".formatted(name, age);"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 17);
    }

    @Test
    void leavesStringFormatDisabledBeforeJava15() {
        String source = """
                class Demo {
                    String oldFormat(String name, int age) {
                        return String.format("Hello %s, age %d", name, age);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("String.format"));
    }

    @Test
    void formattedRewritePreservesRuntimeValueIncludingPercentSigns() {
        String source = """
                class Demo {
                    static String banner() {
                        String name = "Ada";
                        int pct = 100;
                        return "[" + pct + "%] Hello " + name + "!";
                    }
                }
                """;
        String expected = invokeNoArgMethod("Demo", "banner", source, 21).toString();
        assertEquals("[100%] Hello Ada!", expected);
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        assertTrue(outcome.convertedCode().contains(".formatted("), outcome.convertedCode());
        assertEquals(expected, invokeNoArgMethod("Demo", "banner", outcome.convertedCode(), 21));
    }

    @Test
    void joinRewritePreservesRuntimeValueIncludingNullElements() {
        String source = """
                class Demo {
                    static String csv() {
                        String a = "x";
                        String b = null;
                        String c = "z";
                        return a + ", " + b + ", " + c;
                    }
                }
                """;
        String expected = invokeNoArgMethod("Demo", "csv", source, 21).toString();
        assertEquals("x, null, z", expected);
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("String.join(\", \", a, b, c)"), outcome.convertedCode());
        assertEquals(expected, invokeNoArgMethod("Demo", "csv", outcome.convertedCode(), 21));
    }

    @Test
    void leavesPureLiteralConcatenationAlone() {
        String source = """
                class Demo {
                    String json() {
                        return "{\\n"
                                + "  \\"ok\\": true\\n"
                                + "}";
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.changes().isEmpty());
        assertFalse(outcome.convertedCode().contains("String.join("));
    }

    @Test
    void ignoresNonStringOperandsAndMixedSeparators() {
        String source = """
                class Demo {
                    String mixed(String a, String b, int n) {
                        return a + ", " + b + ";" + n;
                    }

                    String numeric(int a, int b) {
                        return a + " and " + b;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        // "a + \" and \" + b" has non-String operands before/after, so formatted() is not applicable.
        assertFalse(outcome.convertedCode().contains(".formatted("));
        assertFalse(outcome.convertedCode().contains("String.join("));
    }
}
