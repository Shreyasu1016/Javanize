package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiamondOperatorRuleTest {

    private static final String RULE = "diamond-operator";

    @Test
    void replacesRepeatedTypeArgumentsWithDiamond() {
        String source = """
                import java.util.ArrayList;
                import java.util.HashMap;
                import java.util.List;
                import java.util.Map;

                class Demo {
                    void run() {
                        List<String> names = new ArrayList<String>();
                        Map<String, Integer> counts = new HashMap<String, Integer>();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("List<String> names = new ArrayList<>();"), code);
        assertTrue(code.contains("Map<String, Integer> counts = new HashMap<>();"), code);
        assertEquals(2, outcome.changes().size());
        assertCompiles(code, 8);
    }

    @Test
    void keepsConstructorArgumentsAndQualifiedType() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    void run(List<String> source) {
                        List<String> copy = new ArrayList<String>(source);
                        List<String> linked = new java.util.LinkedList<String>();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("List<String> copy = new ArrayList<>(source);"), code);
        assertTrue(code.contains("List<String> linked = new java.util.LinkedList<>();"), code);
        assertCompiles(code, 8);
    }

    @Test
    void leavesCreationWithoutMatchingDeclaredTypeArgumentsAlone() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    void run() {
                        Object anything = new ArrayList<String>();
                        List<String> direct = new ArrayList<String>() {
                            @Override
                            public String toString() {
                                return "custom";
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void warnsWhenTypeArgumentsDifferBetweenDeclarationAndCreation() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    void run() {
                        List<? extends Number> numbers = new ArrayList<Integer>();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("differ"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesAlreadyDiamondOrNonGenericCreationsAlone() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    void run() {
                        List<String> names = new ArrayList<>();
                        StringBuilder builder = new StringBuilder();
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertFalse(outcome.convertedCode().contains("<>>"));
    }
}
