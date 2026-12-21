package com.javamodernizer.engine;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransformationEngineTest {

    private final RuleRegistry registry = new RuleRegistry();
    private final TransformationEngine engine = new TransformationEngine(registry);

    @Test
    void registryExposesTwentyFourRulesInDeterministicOrder() {
        List<String> ids = registry.ids();
        assertEquals(24, ids.size());
        assertEquals(List.of(
                "anonymous-to-lambda",
                "lambda-to-method-reference",
                "diamond-operator",
                "try-with-resources",
                "enhanced-for",
                "iterator-for-each",
                "collection-factory",
                "stream-pipeline",
                "text-block",
                "string-join-formatted",
                "switch-expression",
                "instanceof-pattern",
                "record-class",
                "multi-catch",
                "var-local",
                "java-time",
                "module-imports",
                "io-methods",
                "unnamed-variables",
                "sequenced-collections",
                "markdown-doc-comments",
                "flexible-constructor",
                "scoped-value",
                "compact-source-file"), ids);
        for (int i = 1; i < registry.rules().size(); i++) {
            assertTrue(registry.rules().get(i - 1).order() < registry.rules().get(i).order());
        }
    }

    @Test
    void everyRuleHasUniqueIdNameDescriptionAndSaneVersion() {
        Set<String> ids = new LinkedHashSet<>();
        Set<String> names = new LinkedHashSet<>();
        for (Rule rule : registry.rules()) {
            assertTrue(ids.add(rule.id()), "duplicate id " + rule.id());
            assertTrue(names.add(rule.name()), "duplicate name " + rule.name());
            assertFalse(rule.description().isBlank());
            assertTrue(rule.minVersion() >= 8, "min version must be a supported release");
            assertTrue(rule.minVersion() <= 25, "min version must not exceed Java 25");
        }
    }

    @Test
    void parseFailureReturnsErrorsWithLineAndColumnAndEmptyCode() {
        String broken = "class Demo {\n    void run() {\n        int x = ;\n    }\n}\n";
        ConversionOutcome outcome = engine.convert(broken, 21, Set.copyOf(registry.ids()));

        assertTrue(outcome.hasErrors());
        assertEquals("", outcome.convertedCode());
        assertTrue(outcome.changes().isEmpty());
        assertTrue(outcome.warnings().isEmpty());
        ConversionError first = outcome.errors().get(0);
        assertNotNull(first.message());
        assertFalse(first.message().isBlank());
        assertEquals(3, first.line());
        assertNotNull(first.column());
        assertTrue(first.column() >= 1);
    }

    @Test
    void unclosedBraceIsReportedAsParseFailure() {
        ConversionOutcome outcome = engine.convert("class Demo {\n    void run() {\n", 21, Set.copyOf(registry.ids()));
        assertTrue(outcome.hasErrors());
        assertEquals("", outcome.convertedCode());
        assertFalse(outcome.errors().isEmpty());
    }

    @Test
    void sourceWithoutAnyApplicableConstructIsReturnedByteForByte() {
        String source = "class Demo {\n    // keep this comment\n    int answer() {\n        return 42;\n    }\n}\n";
        ConversionOutcome outcome = engine.convert(source, 21, Set.copyOf(registry.ids()));
        assertFalse(outcome.hasErrors());
        assertTrue(outcome.changes().isEmpty());
        assertTrue(outcome.warnings().isEmpty());
        assertEquals(source, outcome.convertedCode());
    }

    @Test
    void disabledRulesDoNotRun() {
        String source = "class Demo {\n    int sum(int[] values) {\n        int total = 0;\n        for (int i = 0; i < values.length; i++) {\n            total += values[i];\n        }\n        return total;\n    }\n}\n";
        ConversionOutcome none = engine.convert(source, 21, Set.of());
        assertTrue(none.changes().isEmpty());
        assertEquals(source, none.convertedCode());

        ConversionOutcome onlyEnhancedFor = engine.convert(source, 21, Set.of("enhanced-for"));
        assertEquals(List.of("enhanced-for"), onlyEnhancedFor.changes().stream().map(ChangeRecord::rule).distinct().toList());
        assertTrue(onlyEnhancedFor.convertedCode().contains("for (int item : values)"));
    }

    @Test
    void rulesAreVersionGated() {
        String source = "import java.util.ArrayList;\nimport java.util.List;\n\nclass Demo {\n    List<String> names() {\n        List<String> names = new ArrayList<String>();\n        String greeting = \"hi\";\n        return names;\n    }\n}\n";

        ConversionOutcome java8 = engine.convert(source, 8, Set.copyOf(registry.ids()));
        assertTrue(java8.convertedCode().contains("new ArrayList<>()"), "diamond is available in Java 8");
        assertTrue(java8.convertedCode().contains("String greeting = \"hi\";"), "var must not be used for Java 8");
        assertFalse(java8.changes().stream().anyMatch(c -> c.rule().equals("var-local")));

        ConversionOutcome java11 = engine.convert(source, 11, Set.copyOf(registry.ids()));
        assertTrue(java11.convertedCode().contains("var greeting = \"hi\";"));
        assertTrue(java11.changes().stream().anyMatch(c -> c.rule().equals("var-local")));
    }

    @Test
    void changesAndWarningsAreSortedByLine() {
        String source = """
                import java.util.Date;
                import java.util.ArrayList;
                import java.util.List;

                class Demo {
                    Date now() {
                        return new Date();
                    }

                    List<String> empty() {
                        List<String> list = new ArrayList<String>();
                        return list;
                    }
                }
                """;
        ConversionOutcome outcome = engine.convert(source, 21, Set.copyOf(registry.ids()));
        assertFalse(outcome.changes().isEmpty());
        assertFalse(outcome.warnings().isEmpty());
        for (int i = 1; i < outcome.changes().size(); i++) {
            assertTrue(outcome.changes().get(i - 1).line() <= outcome.changes().get(i).line());
        }
        for (int i = 1; i < outcome.warnings().size(); i++) {
            assertTrue(outcome.warnings().get(i - 1).line() <= outcome.warnings().get(i).line());
        }
        assertTrue(outcome.changes().stream().allMatch(c -> c.line() > 0), "every change points at an input line");
    }

    @Test
    void changeRecordsCarryRuleIdNameAndLine() {
        String source = "class Demo {\n    String greet(String name) {\n        return \"Hello \" + name;\n    }\n}\n";
        ConversionOutcome outcome = engine.convert(source, 21, Set.of("string-join-formatted"));
        assertEquals(1, outcome.changes().size());
        ChangeRecord change = outcome.changes().get(0);
        assertEquals("string-join-formatted", change.rule());
        assertEquals(registry.find("string-join-formatted").orElseThrow().name(), change.ruleName());
        assertEquals(3, change.line());
        assertTrue(change.description().contains("formatted"));
    }

    @Test
    void outputCanBeConvertedAgainWithoutNewChanges() {
        String source = "import java.util.ArrayList;\nimport java.util.List;\n\nclass Demo {\n    List<String> copy(List<String> input) {\n        List<String> result = new ArrayList<String>();\n        for (String s : input) {\n            result.add(s);\n        }\n        return result;\n    }\n}\n";
        ConversionOutcome first = engine.convert(source, 21, Set.copyOf(registry.ids()));
        assertFalse(first.changes().isEmpty());
        ConversionOutcome second = engine.convert(first.convertedCode(), 21, Set.copyOf(registry.ids()));
        assertTrue(second.errors().isEmpty());
        assertTrue(second.changes().isEmpty(), () -> "Expected idempotent output but got: " + second.changes());
        assertEquals(first.convertedCode(), second.convertedCode());
    }

    @Test
    void commentsAndFormattingOutsideRewritesArePreserved() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;

                /** A documented class. */
                class Demo {
                    // keep this comment
                    List<String> names() {
                        List<String> names = new ArrayList<String>(); // trailing note
                        return names;
                    }
                }
                """;
        ConversionOutcome outcome = engine.convert(source, 21, Set.of("diamond-operator"));
        String converted = outcome.convertedCode();
        assertTrue(converted.contains("/** A documented class. */"));
        assertTrue(converted.contains("// keep this comment"));
        assertTrue(converted.contains("// trailing note"));
        assertTrue(converted.contains("new ArrayList<>()"));
    }
}
