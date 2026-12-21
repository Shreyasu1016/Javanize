package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StreamPipelineRuleTest {

    private static final String RULE = "stream-pipeline";

    @Test
    void convertsFilterAndMapLoopToStreamPipeline() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> activeNames(List<String> names) {
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            if (name.startsWith("A")) {
                                result.add(name.toUpperCase());
                            }
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("List<String> result = names.stream()"), code);
        assertTrue(code.contains(".filter((String name) -> name.startsWith(\"A\"))"), code);
        assertTrue(code.contains(".map((String name) -> name.toUpperCase())"), code);
        assertTrue(code.contains(".collect(Collectors.toList());"), code);
        assertTrue(code.contains("import java.util.stream.Collectors;"), code);
        assertFalse(code.contains("for (String name : names)"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsMapOnlyLoopToStreamPipeline() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<Integer> lengths(List<String> words) {
                        List<Integer> lengths = new ArrayList<>();
                        for (String w : words) {
                            lengths.add(w.length());
                        }
                        return lengths;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("words.stream().map((String w) -> w.length()).collect(Collectors.toList());"), code);
        assertFalse(code.contains(".filter("), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsContinueGuardShapeToFilter() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> longNames(List<String> names) {
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            if (name.length() < 4) {
                                continue;
                            }
                            result.add(name);
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("names.stream().filter("), code);
        assertTrue(code.contains(".collect(Collectors.toList());"), code);
        assertFalse(code.contains(".map("), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsLoopOverLinkedListContainerToo() {
        String source = """
                import java.util.LinkedList;
                import java.util.List;

                class Demo {
                    List<String> copyUpper(List<String> names) {
                        List<String> result = new LinkedList<>();
                        for (String name : names) {
                            result.add(name.toUpperCase());
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("names.stream().map("), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void skipsPlainCopyLoops() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> copy(List<String> names) {
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            result.add(name);
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void warnsWhenLoopBodyCapturesReassignedLocal() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> longerThan(List<String> names) {
                        int min = 3;
                        min = 5;
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            if (name.length() > min) {
                                result.add(name);
                            }
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("min"), outcome.warnings().get(0).message());
        assertTrue(outcome.warnings().get(0).message().contains("reassigned"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenLoopModifiesSourceCollection() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> filterInPlace(List<String> names) {
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            if (names.remove(name)) {
                                result.add(name);
                            }
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("modifies the source collection"), outcome.warnings().get(0).message());
    }

    @Test
    void ignoresLoopsOverArraysAndMismatchedElementTypes() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    List<String> upper(String[] names) {
                        List<String> result = new ArrayList<>();
                        for (String name : names) {
                            result.add(name.toUpperCase());
                        }
                        return result;
                    }

                    List<String> widened(List<String> names) {
                        List<String> result = new ArrayList<>();
                        for (CharSequence name : names) {
                            result.add(name.toString());
                        }
                        return result;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
