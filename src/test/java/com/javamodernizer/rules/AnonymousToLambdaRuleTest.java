package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnonymousToLambdaRuleTest {

    private static final String RULE = "anonymous-to-lambda";

    @Test
    void convertsRunnableAnonymousClassToLambda() {
        String source = """
                class Demo {
                    void run() {
                        Runnable r = new Runnable() {
                            @Override
                            public void run() {
                                System.out.println("hi");
                            }
                        };
                        r.run();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("Runnable r = () -> System.out.println(\"hi\");"), code);
        assertFalse(code.contains("new Runnable"), code);
        assertEquals(1, outcome.changes().size());
        assertEquals(3, outcome.changes().get(0).line());
        assertTrue(outcome.changes().get(0).description().contains("Runnable"));
        assertCompiles(code, 8);
    }

    @Test
    void convertsCallableWithReturnValueToExpressionLambda() {
        String source = """
                import java.util.concurrent.Callable;

                class Demo {
                    Callable<Integer> task() {
                        return new Callable<Integer>() {
                            @Override
                            public Integer call() {
                                return 42;
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("return () -> 42;"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void keepsBlockBodyWhenLambdaHasSeveralStatements() {
        String source = """
                class Demo {
                    Runnable task() {
                        return new Runnable() {
                            @Override
                            public void run() {
                                System.out.println("one");
                                System.out.println("two");
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("() -> {"), code);
        assertTrue(code.contains("System.out.println(\"one\");"), code);
        assertTrue(code.contains("System.out.println(\"two\");"), code);
        assertFalse(code.contains("@Override"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsParameterizedLambda() {
        String source = """
                import java.util.function.Function;

                class Demo {
                    Function<String, Integer> length() {
                        return new Function<String, Integer>() {
                            @Override
                            public Integer apply(String s) {
                                return s.length();
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("return (String s) -> s.length();"), outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void leavesAnonymousClassUsingThisUnchangedWithWarning() {
        String source = """
                class Demo {
                    Runnable task() {
                        return new Runnable() {
                            @Override
                            public void run() {
                                System.out.println(this);
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("this"), outcome.warnings().get(0).message());
        assertEquals(source, outcome.convertedCode());
    }

    @Test
    void leavesAnonymousClassWithExtraMethodUnchanged() {
        String source = """
                class Demo {
                    Runnable task() {
                        return new Runnable() {
                            @Override
                            public void run() {
                                System.out.println("hi");
                            }

                            public void helper() {
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty(), "extra methods are simply not a lambda candidate");
    }

    @Test
    void warnsWhenInterfaceIsNotAProvenFunctionalInterface() {
        String source = """
                class Demo {
                    Object task() {
                        return new MagicCallback() {
                            public void onDone() {
                                System.out.println("done");
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("MagicCallback"));
    }

    @Test
    void warnsWhenMethodDoesNotMatchTheSingleAbstractMethod() {
        String source = """
                class Demo {
                    interface Task {
                        void execute();
                    }

                    Task task() {
                        return new Task() {
                            public void run() {
                                System.out.println("wrong name");
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("does not match"), outcome.warnings().get(0).message());
    }

    @Test
    void convertsAnonymousClassImplementingLocalFunctionalInterface() {
        String source = """
                class Demo {
                    interface Greeter {
                        String greet(String name);
                    }

                    Greeter greeter() {
                        return new Greeter() {
                            @Override
                            public String greet(String name) {
                                return "Hello " + name;
                            }
                        };
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("return (String name) -> \"Hello \" + name;"),
                outcome.convertedCode());
        assertCompiles(outcome.convertedCode(), 8);
    }
}
