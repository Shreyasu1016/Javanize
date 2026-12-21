package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordClassRuleTest {

    private static final String RULE = "record-class";

    @Test
    void convertsImmutableDataClassWithGettersToRecord() {
        String source = """
                class Demo {
                    static class Point {
                        private final int x;
                        private final int y;

                        Point(int x, int y) {
                            this.x = x;
                            this.y = y;
                        }

                        int getX() {
                            return x;
                        }

                        int getY() {
                            return y;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("static record Point(int x, int y) {"), code);
        assertTrue(code.contains("int getX() {"), code);
        assertTrue(code.contains("return x;"), code);
        assertFalse(code.contains("this.x = x"), code);
        assertFalse(code.contains("private final int x;"), code);
        assertEquals(1, outcome.changes().size());
        assertEquals(1, outcome.warnings().size());
        String warning = outcome.warnings().get(0).message();
        assertTrue(warning.contains("equals/hashCode/toString"), warning);
        assertCompiles(code, 17);
    }

    @Test
    void convertsPublicTopLevelDataClass() {
        String source = """
                public class Person {
                    private final String name;
                    private final int age;

                    public Person(String name, int age) {
                        this.name = name;
                        this.age = age;
                    }

                    public String getName() {
                        return name;
                    }

                    public int getAge() {
                        return age;
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("public record Person(String name, int age) {"), code);
        assertTrue(code.contains("public String getName() {"), code);
        assertCompiles(code, 17);
    }

    @Test
    void doesNotWarnWhenClassDeclaresEqualsHashCodeAndToString() {
        String source = """
                class Demo {
                    static final class Point {
                        private final int x;
                        private final int y;

                        Point(int x, int y) {
                            this.x = x;
                            this.y = y;
                        }

                        @Override
                        public boolean equals(Object other) {
                            if (!(other instanceof Point)) {
                                return false;
                            }
                            Point p = (Point) other;
                            return p.x == x && p.y == y;
                        }

                        @Override
                        public int hashCode() {
                            return 31 * x + y;
                        }

                        @Override
                        public String toString() {
                            return "Point[" + x + ", " + y + "]";
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("static final record Point(int x, int y) {"), code);
        assertTrue(outcome.warnings().isEmpty(), () -> "unexpected warnings: " + outcome.warnings());
        assertCompiles(code, 17);
    }

    @Test
    void keepsStaticFieldsAndStaticMethods() {
        String source = """
                class Demo {
                    static class Money {
                        private static final String CURRENCY = "EUR";
                        private final long cents;

                        Money(long cents) {
                            this.cents = cents;
                        }

                        static String currency() {
                            return CURRENCY;
                        }

                        long centsValue() {
                            return cents;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 17, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("record Money(long cents) {"), code);
        assertTrue(code.contains("private static final String CURRENCY = \"EUR\";"), code);
        assertTrue(code.contains("static String currency() {"), code);
        assertTrue(code.contains("long centsValue() {"), code);
        assertCompiles(code, 17);
    }

    @Test
    void warnsAndSkipsClassWithMethodNamedLikeItsComponent() {
        String source = """
                class Demo {
                    static class Money {
                        private final long cents;

                        Money(long cents) {
                            this.cents = cents;
                        }

                        long cents() {
                            return cents;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("clash with the record accessor"),
                outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsMutableNearMissDataClass() {
        String source = """
                class Demo {
                    static class Counter {
                        private int count;

                        Counter(int count) {
                            this.count = count;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("private and final"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsNonStaticInnerClass() {
        String source = """
                class Outer {
                    class Inner {
                        private final int x;

                        Inner(int x) {
                            this.x = x;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("not static"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsAndSkipsClassWhoseConstructorDoesMoreThanAssignFields() {
        String source = """
                class Demo {
                    static class Range {
                        private final int low;
                        private final int high;

                        Range(int low, int high) {
                            if (low > high) {
                                throw new IllegalArgumentException("low > high");
                            }
                            this.low = low;
                            this.high = high;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("not a plain canonical constructor"),
                outcome.warnings().get(0).message());
    }

    @Test
    void skipsClassesWithNonPrivateFieldsOrExtraConstructors() {
        String source = """
                class Demo {
                    static class Pair {
                        final int a;
                        final int b;

                        Pair(int a, int b) {
                            this.a = a;
                            this.b = b;
                        }
                    }

                    static class TwoWays {
                        private final int x;

                        TwoWays(int x) {
                            this.x = x;
                        }

                        TwoWays() {
                            this(0);
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 17, source);
        assertTrue(outcome.warnings().size() >= 1);
    }

    @Test
    void ignoresOrdinaryServiceClassesWithoutFields() {
        String source = """
                class Demo {
                    static class Service {
                        String hello() {
                            return "hello";
                        }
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
                    static class Point {
                        private final int x;
                        private final int y;

                        Point(int x, int y) {
                            this.x = x;
                            this.y = y;
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 11, source);
        assertTrue(outcome.convertedCode().contains("static class Point"));
    }
}
