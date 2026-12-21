package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SwitchExpressionRuleTest {

    private static final String RULE = "switch-expression";

    @Test
    void convertsAssignmentSwitchToSwitchExpression() {
        String source = """
                class Demo {
                    String dayName(int day) {
                        String result;
                        switch (day) {
                            case 1:
                                result = "Mon";
                                break;
                            case 2:
                            case 3:
                                result = "Tue/Wed";
                                break;
                            default:
                                result = "Other";
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("String result = switch"), code);
        assertTrue(code.contains("case 1 -> \"Mon\";"), code);
        assertTrue(code.contains("case 2 -> \"Tue/Wed\";"), code);
        assertTrue(code.contains("case 3 -> \"Tue/Wed\";"), code);
        assertTrue(code.contains("default -> \"Other\";"), code);
        assertFalse(code.contains("break;"), code);
        assertFalse(code.contains("result = \"Mon\""), code);
        assertCompiles(code, 17);
    }

    @Test
    void convertsReturningSwitchToReturnSwitchExpression() {
        String source = """
                class Demo {
                    int classify(int x) {
                        switch (x) {
                            case 0:
                                return 10;
                            case 1:
                                return 20;
                            default:
                                return 30;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("return switch"), code);
        assertTrue(code.contains("case 0 -> 10;"), code);
        assertTrue(code.contains("case 1 -> 20;"), code);
        assertTrue(code.contains("default -> 30;"), code);
        assertFalse(code.contains("return 10;"), code);
        assertCompiles(code, 17);
    }

    @Test
    void convertsStatementSwitchToArrowSyntax() {
        String source = """
                class Demo {
                    void print(int x) {
                        switch (x) {
                            case 1:
                                System.out.println("one");
                                break;
                            case 2:
                                System.out.println("two");
                                break;
                            default:
                                System.out.println("other");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("case 1 -> System.out.println(\"one\");"), code);
        assertTrue(code.contains("case 2 -> System.out.println(\"two\");"), code);
        assertTrue(code.contains("default -> System.out.println(\"other\");"), code);
        assertFalse(code.contains("break;"), code);
        assertCompiles(code, 17);
    }

    @Test
    void supportsThrowArmsInReturnSwitchExpression() {
        String source = """
                class Demo {
                    int parse(String value) {
                        switch (value) {
                            case "a":
                                return 1;
                            default:
                                throw new IllegalArgumentException("unknown");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("return switch"), code);
        assertTrue(code.contains("case \"a\" -> 1;"), code);
        assertTrue(code.contains("throw new IllegalArgumentException(\"unknown\")"), code);
        assertCompiles(code, 17);
    }

    @Test
    void leavesFallThroughSwitchUnchangedWithWarning() {
        String source = """
                class Demo {
                    void print(int x) {
                        switch (x) {
                            case 1:
                                System.out.println("one");
                            case 2:
                                System.out.println("two");
                                break;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("fall-through"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesSwitchThatSharesLocalVariablesUnchangedWithWarning() {
        String source = """
                class Demo {
                    void run(int x) {
                        switch (x) {
                            case 1:
                                int y = 1;
                                System.out.println(y);
                                break;
                            case 2:
                                y = 2;
                                System.out.println(y);
                                break;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("share local variables"), outcome.warnings().get(0).message());
    }

    @Test
    void doesNotTurnAssignmentWithoutDefaultIntoSwitchExpression() {
        String source = """
                class Demo {
                    String label(int x) {
                        String result = "other";
                        switch (x) {
                            case 1:
                                result = "one";
                                break;
                            case 2:
                                result = "two";
                                break;
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertFalse(code.contains("String result = switch"), code);
        assertTrue(code.contains("String result = \"other\";"), code);
        assertTrue(code.contains("case 1 -> result = \"one\";"), code);
        assertTrue(code.contains("case 2 -> result = \"two\";"), code);
        assertCompiles(code, 17);
    }

    @Test
    void ruleIsNotAppliedBelowJava14() {
        String source = """
                class Demo {
                    int classify(int x) {
                        switch (x) {
                            case 0:
                                return 10;
                            default:
                                return 30;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("case 0:"));
        assertFalse(outcome.convertedCode().contains("->"));
    }

    @Test
    void leavesAlreadyArrowSwitchesAlone() {
        String source = """
                class Demo {
                    int classify(int x) {
                        return switch (x) {
                            case 0 -> 10;
                            default -> 30;
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
