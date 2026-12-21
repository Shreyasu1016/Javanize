package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IteratorForEachRuleTest {

    private static final String RULE = "iterator-for-each";

    @Test
    void convertsRemovalLoopToRemoveIf() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    void clean(List<String> names) {
                        Iterator<String> it = names.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            if (name.isEmpty()) {
                                it.remove();
                            }
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("names.removeIf((String name) -> name.isEmpty());"), code);
        assertFalse(code.contains("Iterator<String>"), code);
        assertFalse(code.contains("while"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsForLoopIteratorToEnhancedFor() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    void print(List<String> names) {
                        for (Iterator<String> it = names.iterator(); it.hasNext();) {
                            String name = it.next();
                            System.out.println(name);
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (String name : names) {"), code);
        assertTrue(code.contains("System.out.println(name);"), code);
        assertFalse(code.contains("hasNext"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsWhileIteratorToEnhancedFor() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    int totalLength(List<String> names) {
                        int total = 0;
                        Iterator<String> it = names.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            total += name.length();
                        }
                        return total;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("for (String name : names) {"), code);
        assertTrue(code.contains("total += name.length();"), code);
        assertCompiles(code, 8);
    }

    @Test
    void leavesLoopAloneWhenIteratorIsUsedAfterTheLoop() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    void print(List<String> names) {
                        Iterator<String> it = names.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            System.out.println(name);
                        }
                        System.out.println(it);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("used after the loop"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesLoopAloneWhenIteratorIsUsedForMoreThanNextAndRemove() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    void print(List<String> names) {
                        Iterator<String> it = names.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            if (name.isEmpty()) {
                                it.remove();
                            }
                            System.out.println(it);
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("next()/remove()"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenRemoveIfCannotBeProvenOnCustomIterable() {
        String source = """
                import java.util.Iterator;

                class Demo {
                    static class Bag implements Iterable<String> {
                        @Override
                        public Iterator<String> iterator() {
                            return null;
                        }
                    }

                    void clean(Bag bag) {
                        Iterator<String> it = bag.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            if (name.isEmpty()) {
                                it.remove();
                            }
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("supports removeIf"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenRemoveIfPredicateCapturesNonEffectivelyFinalLocal() {
        String source = """
                import java.util.Iterator;
                import java.util.List;

                class Demo {
                    void clean(List<String> names) {
                        String target = "a";
                        target = "b";
                        Iterator<String> it = names.iterator();
                        while (it.hasNext()) {
                            String name = it.next();
                            if (name.equals(target)) {
                                it.remove();
                            }
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("effectively-final"), outcome.warnings().get(0).message());
    }

    @Test
    void ignoresWhileLoopsThatDoNotFollowTheIteratorPattern() {
        String source = """
                class Demo {
                    int countdown(int n) {
                        while (n > 0) {
                            n--;
                        }
                        return n;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
        assertEquals(source, outcome.convertedCode());
    }
}
