package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopedValueRuleTest {

    private static final String RULE = "scoped-value";

    @Test
    void warnsAboutThreadLocalUsage() {
        String source = """
                class Demo {
                    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

                    void set(String value) {
                        CURRENT.set(value);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size(), outcome.warnings().toString());
        assertTrue(outcome.warnings().get(0).message().contains("ScopedValue"),
                outcome.warnings().get(0).message());
    }

    @Test
    void warnsAboutThreadLocalFactoryCalls() {
        String source = """
                class Demo {
                    private static final ThreadLocal<Integer> COUNT = ThreadLocal.withInitial(() -> 0);
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size(), outcome.warnings().toString());
        assertTrue(outcome.warnings().get(0).message().contains("ScopedValue"));
    }

    @Test
    void ignoresUnrelatedTypes() {
        String source = """
                class Demo {
                    String value = "x";

                    String get() {
                        return value;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
