package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlexibleConstructorRuleTest {

    private static final String RULE = "flexible-constructor";

    @Test
    void suggestsMovingAStaticHelperBeforeSuper() {
        String source = """
                class Base {
                    Base(int x) {
                    }
                }

                class Sub extends Base {
                    Sub(int x) {
                        super(check(x));
                    }

                    private static int check(int x) {
                        if (x < 0) {
                            throw new IllegalArgumentException();
                        }
                        return x;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        String message = outcome.warnings().get(0).message();
        assertTrue(message.contains("JEP 513"), message);
        assertTrue(message.contains("check"), message);
    }

    @Test
    void doesNotWarnForInstanceHelpers() {
        String source = """
                class Base {
                    Base(int x) {
                    }
                }

                class Sub extends Base {
                    Sub(int x) {
                        super(check(x));
                    }

                    private int check(int x) {
                        return x;
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().isEmpty(), outcome.warnings().toString());
    }

    @Test
    void doesNotWarnWithoutAnExplicitInvocation() {
        String source = """
                class Demo {
                    Demo(int x) {
                        System.out.println(x);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().isEmpty(), outcome.warnings().toString());
    }
}
