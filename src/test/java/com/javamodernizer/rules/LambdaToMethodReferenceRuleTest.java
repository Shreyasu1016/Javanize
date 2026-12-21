package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LambdaToMethodReferenceRuleTest {

    private static final String RULE = "lambda-to-method-reference";

    @Test
    void convertsForEachLambdaToBoundMethodReference() {
        String source = """
                import java.util.List;

                class Demo {
                    void run(List<String> names) {
                        names.forEach(s -> System.out.println(s));
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("names.forEach(System.out::println);"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void convertsUnboundInstanceCallsUsingFunctionalInterfaceType() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    void run() {
                        Function<String, Integer> length = s -> s.length();
                        Function<String, String> trim = s -> s.trim();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("Function<String, Integer> length = String::length;"), code);
        assertTrue(code.contains("Function<String, String> trim = String::trim;"), code);
        assertEquals(2, outcome.changes().size());
        assertCompiles(code, 8);
    }

    @Test
    void convertsUnboundInstanceCallWithTwoParameters() {
        String source = """
                import java.util.function.BiFunction;

                class Demo {
                    void run() {
                        BiFunction<String, String, Boolean> starts = (a, b) -> a.startsWith(b);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("BiFunction<String, String, Boolean> starts = String::startsWith;"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void convertsExplicitlyTypedLambdaParameter() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    void run() {
                        Function<String, Integer> length = (String s) -> s.length();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("String::length"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void convertsConstructorLambdaToConstructorReference() {
        String source = """
                import java.util.ArrayList;
                import java.util.List;
                import java.util.function.Supplier;

                class Demo {
                    Supplier<List<String>> factory() {
                        return () -> new ArrayList<>();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("return ArrayList::new;"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void convertsUnqualifiedCallToThisOrStaticReference() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    String clean(String value) {
                        return value.trim();
                    }

                    static String shout(String value) {
                        return value.toUpperCase();
                    }

                    void run() {
                        Function<String, String> a = s -> clean(s);
                        Function<String, String> b = s -> shout(s);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("Function<String, String> a = this::clean;"), code);
        assertTrue(code.contains("Function<String, String> b = Demo::shout;"), code);
        assertCompiles(code, 8);
    }

    @Test
    void leavesLambdaWithComputedBodyUnchanged() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    void run() {
                        Function<String, Integer> f = s -> s.length() + 1;
                        Function<String, Integer> g = s -> {
                            int n = s.length();
                            return n * 2;
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
        assertEquals(source, outcome.convertedCode());
    }

    @Test
    void leavesLambdaWithCapturedNonFinalReceiverUnchangedWithWarning() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    void run() {
                        String prefix = "a";
                        prefix = "b";
                        Function<String, Boolean> f = s -> prefix.startsWith(s);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("effectively final"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesLambdasWhoseArgumentsAreReorderedOrRepeated() {
        String source = """
                import java.util.function.BiFunction;
                import java.util.function.Function;

                class Demo {
                    void run() {
                        BiFunction<String, String, String> a = (x, y) -> x.concat(x);
                        Function<String, Integer> b = s -> s.indexOf("a", 0);
                        Function<String, String> c = s -> s.replace("a", "b");
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertFalse(outcome.convertedCode().contains("::"), outcome.convertedCode());
    }
}
