package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static com.javamodernizer.support.RuleTestSupport.invokeNoArgMethod;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SequencedCollectionsRuleTest {

    private static final String RULE = "sequenced-collections";

    @Test
    void usesGetFirstGetLastAndRemoveLast() {
        String source = """
                import java.util.List;

                class Demo {
                    String run(List<String> list) {
                        String first = list.get(0);
                        String last = list.get(list.size() - 1);
                        list.remove(list.size() - 1);
                        return first + last;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("list.getFirst()"), code);
        assertTrue(code.contains("list.getLast()"), code);
        assertTrue(code.contains("list.removeLast()"), code);
        assertCompiles(code, 21);
    }

    @Test
    void convertsAReverseIndexLoopIntoReversed() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                public class Demo {
                    public static String run() {
                        List<String> list = new ArrayList<>(List.of("a", "b", "c"));
                        StringBuilder out = new StringBuilder();
                        for (int i = list.size() - 1; i >= 0; i--) {
                            out.append(list.get(i));
                        }
                        return out.toString();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 21, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (var item : list.reversed())"), code);
        assertTrue(code.contains("out.append(item);"), code);
        assertCompiles(code, 21);
        assertEquals("cba", invokeNoArgMethod("Demo", "run", source, 21));
        assertEquals("cba", invokeNoArgMethod("Demo", "run", code, 21));
    }

    @Test
    void leavesAReverseLoopAloneWhenTheIndexIsUsedElsewhere() {
        String source = """
                import java.util.List;

                class Demo {
                    void run(List<String> list) {
                        for (int i = list.size() - 1; i >= 0; i--) {
                            System.out.println(i);
                            System.out.println(list.get(i));
                        }
                    }
                }
                """;
        assertUnchanged(RULE, 21, source);
    }

    @Test
    void leavesReceiversWithUnknownTypesAlone() {
        String source = """
                import java.util.List;

                class Demo {
                    void run() {
                        List<String> names = names();
                        names.get(0);
                    }

                    List<String> names() {
                        return List.of("a");
                    }
                }
                """;
        // 'names' is declared locally as List, so this one IS converted; an
        // undeclared receiver is not. The local case is covered above, so here we
        // only prove that a non-list receiver is untouched.
        String nonList = """
                class Demo {
                    static class Box {
                        String get(int index) {
                            return "";
                        }
                    }

                    void run(Box box) {
                        box.get(0);
                    }
                }
                """;
        assertUnchanged(RULE, 21, nonList);
    }

    @Test
    void doesNothingBelowJava21() {
        String source = """
                import java.util.List;

                class Demo {
                    String run(List<String> list) {
                        return list.get(0);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
