package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectionFactoryRuleTest {

    private static final String RULE = "collection-factory";

    @Test
    void convertsUnmodifiableWrappersToImmutableFactories() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.HashMap;
                import java.util.HashSet;
                import java.util.List;
                import java.util.Map;
                import java.util.Set;

                class Demo {
                    void run() {
                        List<String> a = Collections.unmodifiableList(Arrays.asList("x", "y", "z"));
                        Set<String> b = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("a", "b")));
                        Map<String, Integer> c = Collections.unmodifiableMap(new HashMap<>() {{
                            put("one", 1);
                            put("two", 2);
                        }});
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("List<String> a = List.of(\"x\", \"y\", \"z\");"), code);
        assertTrue(code.contains("Set<String> b = Set.of(\"a\", \"b\");"), code);
        assertTrue(code.contains("Map<String, Integer> c = Map.of(\"one\", 1, \"two\", 2);"), code);
        assertEquals(3, outcome.changes().size());
        assertCompiles(code, 17);
    }

    @Test
    void convertsEmptyAndSingletonCollections() {
        String source = """
                import java.util.Collections;
                import java.util.List;
                import java.util.Map;
                import java.util.Set;

                class Demo {
                    void run() {
                        List<String> emptyList = Collections.emptyList();
                        Set<String> emptySet = Collections.emptySet();
                        Map<String, Integer> emptyMap = Collections.emptyMap();
                        Set<String> one = Collections.singleton("only");
                        List<String> single = Collections.singletonList("single");
                        Map<String, Integer> oneEntry = Collections.singletonMap("k", 1);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 11, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("List<String> emptyList = List.of();"), code);
        assertTrue(code.contains("Set<String> emptySet = Set.of();"), code);
        assertTrue(code.contains("Map<String, Integer> emptyMap = Map.of();"), code);
        assertTrue(code.contains("Set<String> one = Set.of(\"only\");"), code);
        assertTrue(code.contains("List<String> single = List.of(\"single\");"), code);
        assertTrue(code.contains("Map<String, Integer> oneEntry = Map.of(\"k\", 1);"), code);
        assertEquals(6, outcome.changes().size());
        assertCompiles(code, 11);
    }

    @Test
    void addsMissingImportsForFactoryTypes() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;

                class Demo {
                    Object names() {
                        return Collections.unmodifiableList(Arrays.asList("x"));
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 9, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("import java.util.List;"), code);
        assertTrue(code.contains("return List.of(\"x\");"), code);
        assertCompiles(code, 9);
    }

    @Test
    void usesMapOfEntriesWhenMoreThanTenPairs() {
        StringBuilder puts = new StringBuilder();
        for (int i = 0; i <= 10; i++) {
            puts.append("            put(\"k").append(i).append("\", ").append(i).append(");\n");
        }
        String source = """
                import java.util.Collections;
                import java.util.HashMap;
                import java.util.Map;

                class Demo {
                    void run() {
                        Map<String, Integer> map = Collections.unmodifiableMap(new HashMap<>() {{
                """
                + puts
                + """
                        }});
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("Map.ofEntries("), code);
        assertTrue(code.contains("Map.entry(\"k0\", 0)"), code);
        assertTrue(code.contains("Map.entry(\"k10\", 10)"), code);
        assertFalse(code.contains("Map.of(\"k0\""), code);
        assertCompiles(code, 17);
    }

    @Test
    void warnsAndSkipsDuplicateMapKeys() {
        String source = """
                import java.util.Collections;
                import java.util.HashMap;
                import java.util.Map;

                class Demo {
                    void run() {
                        Map<String, Integer> map = Collections.unmodifiableMap(new HashMap<>() {{
                            put("a", 1);
                            put("a", 2);
                        }});
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("duplicate constant"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsDuplicateSetElements() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.HashSet;
                import java.util.Set;

                class Demo {
                    void run() {
                        Set<String> set = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("a", "b", "a")));
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("duplicate constant"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsOrderedBackingCollections() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.LinkedHashSet;
                import java.util.Set;

                class Demo {
                    void run() {
                        Set<String> set = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList("a", "b")));
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("meaningful iteration order"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsElementsThatMayBeNull() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.List;

                class Demo {
                    List<String> list(String maybeNull) {
                        return Collections.unmodifiableList(Arrays.asList("x", maybeNull));
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("non-null"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesCallsWithUnknownElementsAlone() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.List;

                class Demo {
                    List<String> copy(List<String> input) {
                        return Collections.unmodifiableList(Arrays.asList("x", "y"));
                    }
                }
                """;
        // Distinct constants convert; only the immutable wrapper of an arbitrary list is left alone.
        String arbitrary = """
                import java.util.Collections;
                import java.util.List;

                class Demo {
                    List<String> copy(List<String> input) {
                        return Collections.unmodifiableList(input);
                    }
                }
                """;
        ConversionOutcome arbitraryOutcome = assertUnchanged(RULE, 17, arbitrary);
        assertTrue(arbitraryOutcome.warnings().isEmpty());
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        assertTrue(outcome.convertedCode().contains("List.of(\"x\", \"y\")"));
    }

    @Test
    void ruleIsNotAppliedBelowJava9() {
        String source = """
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.List;

                class Demo {
                    List<String> names() {
                        return Collections.unmodifiableList(Arrays.asList("x", "y"));
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("Collections.unmodifiableList"));
    }
}
