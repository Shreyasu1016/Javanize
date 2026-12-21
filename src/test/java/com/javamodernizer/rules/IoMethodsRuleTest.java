package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IoMethodsRuleTest {

    private static final String RULE = "io-methods";

    @Test
    void replacesSystemOutPrintlnAndPrint() {
        String source = """
                class Demo {
                    void run() {
                        System.out.println("hi");
                        System.out.print(42);
                        System.out.println();
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("IO.println(\"hi\");"), code);
        assertTrue(code.contains("IO.print(42);"), code);
        assertTrue(code.contains("IO.println();"), code);
        assertFalse(code.contains("System.out."), code);
        assertEquals(3, outcome.changes().size());
        assertCompiles(code, 25);
    }

    @Test
    void leavesCharArraysAlone() {
        String source = """
                class Demo {
                    void run() {
                        char[] letters = {'a', 'b'};
                        System.out.println(letters);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.convertedCode().contains("System.out.println(letters);"));
    }

    @Test
    void replacesChainedScannerReadAndFoldsThePrompt() {
        String source = """
                import java.util.Scanner;

                class Demo {
                    void run() {
                        System.out.print("Name: ");
                        String name = new Scanner(System.in).nextLine();
                        System.out.println(name);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("String name = IO.readln(\"Name: \");"), code);
        assertFalse(code.contains("System.out.print"), code);
        assertCompiles(code, 25);
    }

    @Test
    void replacesBufferedReaderRead() {
        String source = """
                import java.io.BufferedReader;
                import java.io.InputStreamReader;

                class Demo {
                    void run() throws Exception {
                        String line = new BufferedReader(new InputStreamReader(System.in)).readLine();
                        System.out.println(line);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("String line = IO.readln();"), code);
        assertCompiles(code, 25);
    }

    @Test
    void warnsAboutSystemErrAndPrintf() {
        String source = """
                class Demo {
                    void run() {
                        System.err.println("oops");
                        System.out.printf("%d%n", 1);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(2, outcome.warnings().size());
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("System.err")));
        assertTrue(outcome.warnings().stream().anyMatch(w -> w.message().contains("printf")));
    }

    @Test
    void doesNothingBelowJava25() {
        String source = "class Demo {\n    void run() {\n        System.out.println(\"hi\");\n    }\n}\n";
        ConversionOutcome outcome = assertUnchanged(RULE, 21, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
