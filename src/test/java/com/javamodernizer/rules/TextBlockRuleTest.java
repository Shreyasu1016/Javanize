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

class TextBlockRuleTest {

    private static final String RULE = "text-block";

    @Test
    void convertsMultiLineJsonConcatenationToTextBlock() {
        String source = """
                class Demo {
                    String json() {
                        return "{\\n"
                                + "  \\"name\\": \\"Ada\\",\\n"
                                + "  \\"role\\": \\"engineer\\"\\n"
                                + "}";
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("\"\"\""), code);
        assertTrue(code.contains("\"name\": \"Ada\","), code);
        assertFalse(code.contains("+ \""), code);
        assertCompiles(code, 17);
    }

    @Test
    void textBlockPreservesExactRuntimeValue() {
        String source = """
                class Demo {
                    static String json() {
                        return "{\\n"
                                + "  \\"name\\": \\"Ada\\",\\n"
                                + "  \\"role\\": \\"engineer\\"\\n"
                                + "}";
                    }
                }
                """;
        String expected = "{\n  \"name\": \"Ada\",\n  \"role\": \"engineer\"\n}";
        assertEquals(expected, invokeNoArgMethod("Demo", "json", source, 21));
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        Object actual = invokeNoArgMethod("Demo", "json", outcome.convertedCode(), 21);
        assertEquals(expected, actual);
    }

    @Test
    void textBlockPreservesTrailingSpacesBackslashesAndTrailingNewline() {
        String source = """
                class Demo {
                    static String text() {
                        return "line one  \\n"
                                + "line\\\\two\\n"
                                + "line three\\n";
                    }
                }
                """;
        String expected = "line one  \nline\\two\nline three\n";
        assertEquals(expected, invokeNoArgMethod("Demo", "text", source, 21));
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        Object actual = invokeNoArgMethod("Demo", "text", outcome.convertedCode(), 21);
        assertEquals(expected, actual);
        assertCompiles(outcome.convertedCode(), 21);
    }

    @Test
    void textBlockPreservesPercentSignsAndTabs() {
        String source = """
                class Demo {
                    static String report() {
                        return "100% done\\n"
                                + "\\tindented\\n"
                                + "\\"quoted\\"";
                    }
                }
                """;
        String expected = "100% done\n\tindented\n\"quoted\"";
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        assertEquals(expected, invokeNoArgMethod("Demo", "report", outcome.convertedCode(), 21));
    }

    @Test
    void leavesSingleLineConcatenationAlone() {
        String source = """
                class Demo {
                    String joined() {
                        return "hello " + "world";
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void leavesConcatenationWithNonLiteralOperandsAlone() {
        String source = """
                class Demo {
                    String message(String name) {
                        return "Hello " + name + "\\n"
                                + "Welcome aboard\\n";
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void leavesValuesContainingTripleQuotesAlone() {
        String source = """
                class Demo {
                    String tricky() {
                        return "a\\n"
                                + "\\"\\"\\"\\n"
                                + "b";
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void ruleIsNotAppliedBelowJava15() {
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
        assertFalse(outcome.convertedCode().contains("\"\"\""));
        assertTrue(outcome.changes().isEmpty());
    }
}
