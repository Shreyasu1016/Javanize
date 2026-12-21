package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EnhancedForRuleTest {

    private static final String RULE = "enhanced-for";

    @Test
    void convertsArrayIndexLoopToEnhancedFor() {
        String source = """
                class Demo {
                    int sum(int[] values) {
                        int total = 0;
                        for (int i = 0; i < values.length; i++) {
                            total += values[i];
                        }
                        return total;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (int item : values) {"), code);
        assertTrue(code.contains("total += item;"), code);
        assertFalse(code.contains("values[i]"), code);
        assertEquals(1, outcome.changes().size());
        assertEquals(4, outcome.changes().get(0).line());
        assertCompiles(code, 8);
    }

    @Test
    void convertsListIndexLoopToEnhancedFor() {
        String source = """
                import java.util.List;

                class Demo {
                    int totalLength(List<String> words) {
                        int total = 0;
                        for (int i = 0; i < words.size(); i++) {
                            total += words.get(i).length();
                        }
                        return total;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (String item : words) {"), code);
        assertTrue(code.contains("total += item.length();"), code);
        assertFalse(code.contains("words.get"), code);
        assertCompiles(code, 8);
    }

    @Test
    void usesFreshLoopVariableNameWhenItemIsTaken() {
        String source = """
                class Demo {
                    int sum(int[] values) {
                        int item = 0;
                        for (int i = 0; i < values.length; i++) {
                            item += values[i];
                        }
                        return item;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertFalse(outcome.convertedCode().contains("for (int item : values)"), outcome.convertedCode());
        assertTrue(outcome.convertedCode().contains("for (int item2 : values)"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void leavesLoopThatWritesElementsUnchangedWithWarning() {
        String source = """
                class Demo {
                    void clear(int[] values) {
                        for (int i = 0; i < values.length; i++) {
                            values[i] = 0;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("modifies elements"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesLoopThatUsesIndexForMoreThanElementReadsUnchanged() {
        String source = """
                class Demo {
                    int weighted(int[] values) {
                        int total = 0;
                        for (int i = 0; i < values.length; i++) {
                            total += values[i] * i;
                        }
                        return total;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("more than reading elements"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesLoopThatModifiesTheListUnchangedWithWarning() {
        String source = """
                import java.util.List;

                class Demo {
                    void append(List<String> words) {
                        for (int i = 0; i < words.size(); i++) {
                            words.add(words.get(i));
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("modified inside the loop"), outcome.warnings().get(0).message());
    }

    @Test
    void usesVarForWildcardElementTypesOnlyOnJava10AndLater() {
        String source = """
                import java.util.List;

                class Demo {
                    void print(List<?> items) {
                        for (int i = 0; i < items.size(); i++) {
                            System.out.println(items.get(i));
                        }
                    }
                }
                """;
        ConversionOutcome java8 = assertUnchanged(RULE, 8, source);
        assertEquals(1, java8.warnings().size());
        assertTrue(java8.warnings().get(0).message().contains("var"), java8.warnings().get(0).message());

        ConversionOutcome java11 = convertOk(RULE, 11, source);
        assertTrue(java11.convertedCode().contains("for (var item : items)"), java11.convertedCode());
        assertCompiles(java11.convertedCode(), 11);
    }

    @Test
    void ignoresLoopsThatAreNotSimpleForwardIndexLoops() {
        String source = """
                class Demo {
                    int sum(int[] values) {
                        int total = 0;
                        for (int i = 0; i < values.length; i++) {
                            total += values[i];
                        }
                        for (int i = values.length - 1; i >= 0; i--) {
                            total += values[i];
                        }
                        return total;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertEquals(1, outcome.changes().size());
        assertTrue(outcome.convertedCode().contains("for (int i = values.length - 1; i >= 0; i--)"));
    }
}
