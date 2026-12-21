package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiCatchRuleTest {

    private static final String RULE = "multi-catch";

    @Test
    void mergesConsecutiveIdenticalCatchClausesWithUnrelatedTypes() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void work() throws IOException, SQLException {
                    }

                    void load() {
                        try {
                            work();
                        } catch (IOException e) {
                            System.out.println("failed");
                        } catch (SQLException e) {
                            System.out.println("failed");
                        } catch (RuntimeException e) {
                            System.out.println("runtime");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("catch (IOException | SQLException e) {"), code);
        assertTrue(code.contains("catch (RuntimeException e) {"), code);
        assertEquals(1, outcome.changes().size());
        assertTrue(outcome.changes().get(0).description().contains("2 identical catch clauses"));
        assertCompiles(code, 8);
    }

    @Test
    void mergesThreeClausesIntoOneMultiCatch() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;
                import java.util.concurrent.TimeoutException;

                class Demo {
                    void work() throws IOException, SQLException, TimeoutException {
                    }

                    void load() {
                        try {
                            work();
                        } catch (IOException e) {
                            System.out.println("failed");
                        } catch (SQLException e) {
                            System.out.println("failed");
                        } catch (TimeoutException e) {
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("catch (IOException | SQLException | TimeoutException e) {"), code);
        assertEquals(1, outcome.changes().size());
        assertCompiles(code, 8);
    }

    @Test
    void mergesBodiesThatDifferOnlyInParameterName() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void work() throws IOException, SQLException {
                    }

                    void load() {
                        try {
                            work();
                        } catch (IOException io) {
                            System.out.println("failed: " + io.getMessage());
                        } catch (SQLException sql) {
                            System.out.println("failed: " + sql.getMessage());
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("catch (IOException | SQLException io) {"), code);
        assertTrue(code.contains("io.getMessage()"), code);
        assertCompiles(code, 8);
    }

    @Test
    void leavesCatchClausesWithDifferentBodiesAlone() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void load() {
                        try {
                            System.out.println("work");
                        } catch (IOException e) {
                            System.out.println("io failed");
                        } catch (SQLException e) {
                            System.out.println("sql failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void doesNotMergeRelatedExceptionTypes() {
        String source = """
                import java.io.FileNotFoundException;
                import java.io.IOException;

                class Demo {
                    void load() {
                        try {
                            System.out.println("work");
                        } catch (IOException e) {
                            System.out.println("failed");
                        } catch (FileNotFoundException e) {
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void doesNotMergeNonConsecutiveClauses() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void load() {
                        try {
                            System.out.println("work");
                        } catch (IOException e) {
                            System.out.println("failed");
                        } catch (RuntimeException e) {
                            System.out.println("runtime");
                        } catch (SQLException e) {
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void doesNotMergeWhenCatchParameterIsReassigned() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void load() {
                        try {
                            System.out.println("work");
                        } catch (IOException e) {
                            e = new IOException("wrapped");
                            System.out.println("failed");
                        } catch (SQLException e) {
                            e = new SQLException("wrapped");
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void warnsAndSkipsUnknownCustomExceptionTypes() {
        String source = """
                class Demo {
                    static class FirstException extends Exception {
                    }

                    static class SecondException extends Exception {
                    }

                    void run() {
                        try {
                            System.out.println("work");
                        } catch (FirstException e) {
                            System.out.println("failed");
                        } catch (SecondException e) {
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("Cannot prove"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesExistingMultiCatchAndUnrelatedTryStatementsAlone() {
        String source = """
                import java.io.IOException;
                import java.sql.SQLException;

                class Demo {
                    void load() {
                        try {
                            System.out.println("work");
                        } catch (IOException | SQLException e) {
                            System.out.println("failed");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertFalse(outcome.convertedCode().contains("IOException | SQLException |"));
        assertTrue(outcome.warnings().isEmpty());
    }
}
