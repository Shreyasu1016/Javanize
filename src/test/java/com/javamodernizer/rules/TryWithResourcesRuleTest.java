package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TryWithResourcesRuleTest {

    private static final String RULE = "try-with-resources";

    @Test
    void convertsTryFinallyCloseIntoTryWithResources() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    String read(String path) throws IOException {
                        BufferedReader reader = new BufferedReader(new FileReader(path));
                        try {
                            return reader.readLine();
                        } finally {
                            reader.close();
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("try (BufferedReader reader = new BufferedReader(new FileReader(path))) {"), code);
        assertFalse(code.contains("finally"), code);
        assertTrue(code.contains("return reader.readLine();"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsWhenResourceIsDeclaredInsideTry() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    String read(String path) throws IOException {
                        try {
                            BufferedReader reader = new BufferedReader(new FileReader(path));
                            return reader.readLine();
                        } finally {
                            reader.close();
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("try (BufferedReader reader = new BufferedReader(new FileReader(path))) {"), code);
        assertFalse(code.contains("finally"), code);
        assertCompiles(code, 8);
    }

    @Test
    void convertsNullGuardedCloseInFinally() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    String read(String path) throws IOException {
                        BufferedReader reader = new BufferedReader(new FileReader(path));
                        try {
                            return reader.readLine();
                        } finally {
                            if (reader != null) {
                                reader.close();
                            }
                        }
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 8, source);
        assertTrue(outcome.convertedCode().contains("try (BufferedReader reader = "), outcome.convertedCode());
        assertFalse(outcome.convertedCode().contains("finally"));
        assertCompiles(outcome.convertedCode(), 8);
    }

    @Test
    void leavesResourceUsedAfterTryUnchangedWithWarning() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    void read(String path) throws IOException {
                        BufferedReader reader = new BufferedReader(new FileReader(path));
                        try {
                            System.out.println(reader.readLine());
                        } finally {
                            reader.close();
                        }
                        System.out.println(reader);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("outside the try block"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesTryWhoseFinallyDoesMoreThanCloseUnchanged() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    String read(String path) throws IOException {
                        BufferedReader reader = new BufferedReader(new FileReader(path));
                        try {
                            return reader.readLine();
                        } finally {
                            reader.close();
                            System.out.println("done");
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("simple close"), outcome.warnings().get(0).message());
    }

    @Test
    void leavesTryWithoutFinallyUnchangedSilently() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    String read(String path) throws IOException {
                        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                            return reader.readLine();
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertTrue(outcome.warnings().isEmpty());
    }

    @Test
    void warnsWhenResourceTypeCannotBeProvenAutoCloseable() {
        String source = """
                class Demo {
                    static class Resource {
                        void close() {
                        }
                    }

                    void run() {
                        Resource resource = new Resource();
                        try {
                            System.out.println(resource);
                        } finally {
                            resource.close();
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("AutoCloseable"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenResourceIsReassigned() {
        String source = """
                import java.io.BufferedReader;
                import java.io.FileReader;
                import java.io.IOException;

                class Demo {
                    void read(String path, String other) throws IOException {
                        BufferedReader reader = new BufferedReader(new FileReader(path));
                        try {
                            reader = new BufferedReader(new FileReader(other));
                            System.out.println(reader.readLine());
                        } finally {
                            reader.close();
                        }
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 8, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("reassigned"), outcome.warnings().get(0).message());
    }
}
