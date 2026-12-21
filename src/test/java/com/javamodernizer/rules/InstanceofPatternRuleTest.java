package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceofPatternRuleTest {

    private static final String RULE = "instanceof-pattern";

    @Test
    void combinesInstanceofAndCastInThenBranch() {
        String source = """
                class Demo {
                    int describe(Object obj) {
                        if (obj instanceof String) {
                            String s = (String) obj;
                            return s.length();
                        }
                        return -1;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("if (obj instanceof String s) {"), code);
        assertTrue(code.contains("return s.length();"), code);
        assertFalse(code.contains("(String) obj"), code);
        assertEquals(1, outcome.changes().size());
        assertEquals(3, outcome.changes().get(0).line());
        assertCompiles(code, 17);
    }

    @Test
    void combinesNegatedGuardClauseAndFollowingCast() {
        String source = """
                class Demo {
                    int describe(Object obj) {
                        if (!(obj instanceof Integer)) {
                            return -1;
                        }
                        Integer i = (Integer) obj;
                        return i;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("if (!(obj instanceof Integer i)) {"), code);
        assertTrue(code.contains("return i;"), code);
        assertFalse(code.contains("(Integer) obj"), code);
        assertCompiles(code, 17);
    }

    @Test
    void usesCastVariableNameThatDiffersFromTheType() {
        String source = """
                class Demo {
                    int describe(Object obj) {
                        if (obj instanceof String) {
                            String text = (String) obj;
                            return text.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("if (obj instanceof String text) {"), code);
        assertTrue(code.contains("return text.length();"), code);
        assertCompiles(code, 17);
    }

    @Test
    void warnsWhenOperandIsNotASimpleVariable() {
        String source = """
                class Demo {
                    static class Holder {
                        Object value() {
                            return "x";
                        }
                    }

                    int length(Holder holder) {
                        if (holder.value() instanceof String) {
                            String s = (String) holder.value();
                            return s.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("not a simple variable"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesMismatchedCastTypesAlone() {
        String source = """
                class Demo {
                    int length(Object obj) {
                        if (obj instanceof String) {
                            CharSequence s = (CharSequence) obj;
                            return s.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void leavesThenBranchWhoseFirstStatementIsNotTheCastAlone() {
        String source = """
                class Demo {
                    int length(Object obj) {
                        if (obj instanceof String) {
                            System.out.println("string!");
                            String s = (String) obj;
                            return s.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void leavesGuardClauseWhenThenBranchCanCompleteNormally() {
        String source = """
                class Demo {
                    int length(Object obj) {
                        if (!(obj instanceof String)) {
                            System.out.println("not a string");
                        }
                        String s = (String) obj;
                        return s.length();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void leavesAlreadyPatternMatchedInstanceofAlone() {
        String source = """
                class Demo {
                    int length(Object obj) {
                        if (obj instanceof String s) {
                            return s.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void ruleIsNotAppliedBelowJava16() {
        String source = """
                class Demo {
                    int length(Object obj) {
                        if (obj instanceof String) {
                            String s = (String) obj;
                            return s.length();
                        }
                        return 0;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("String s = (String) obj;"));
    }
}
