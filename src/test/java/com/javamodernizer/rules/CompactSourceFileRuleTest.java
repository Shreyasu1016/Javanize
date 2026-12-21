package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convert;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactSourceFileRuleTest {

    private static final String RULE = "compact-source-file";

    @Test
    void convertsHelloWorldClassIntoCompactSourceFile() {
        String source = """
                import java.util.*;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello, World!");
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("void main()"), code);
        assertFalse(code.contains("class Main"), code);
        assertFalse(code.contains("String[] args"), code);
        assertFalse(code.contains("import java.util.*"), code);
        assertCompiles(code, 25);
    }

    @Test
    void keepsArgsParameterWhenItIsUsed() {
        String source = """
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Args: " + args.length);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("void main(String[] args)"), code);
        assertFalse(code.contains("class Main"), code);
        assertCompiles(code, 25);
    }

    @Test
    void convertsProgramThatReadsInput() {
        String source = """
                import java.util.Scanner;
                public class Echo {
                    public static void main(String[] args) {
                        System.out.print("Name: ");
                        String name = new Scanner(System.in).nextLine();
                        System.out.println("Hello " + name);
                    }
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("void main()"), code);
        assertTrue(code.contains("new Scanner(System.in).nextLine()"), code);
        assertTrue(code.contains("import java.util.Scanner;"), code);
        assertCompiles(code, 25);
    }

    @Test
    void skipsFilesWithAPackageDeclaration() {
        String source = """
                package com.example;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("package declaration"),
                outcome.warnings().get(0).message());
    }

    @Test
    void skipsClassesReferencedByName() {
        String source = """
                public class Main {
                    static final int N = 3;
                    public static void main(String[] args) {
                        System.out.println(Main.N);
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("referenced elsewhere"),
                outcome.warnings().get(0).message());
    }

    @Test
    void skipsInheritance() {
        String source = """
                public class Main extends Base {
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().get(0).message().contains("inheritance"),
                outcome.warnings().get(0).message());
    }

    @Test
    void skipsExplicitConstructors() {
        String source = """
                public class Main {
                    Main() {
                    }
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().get(0).message().contains("constructor"),
                outcome.warnings().get(0).message());
    }

    @Test
    void skipsNestedTypesAndGenerics() {
        String nested = """
                public class Main {
                    static class Helper {
                    }
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        assertTrue(assertUnchanged(RULE, 25, nested).warnings().get(0).message().contains("nested types"));

        String generic = """
                public class Main<T> {
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        assertTrue(assertUnchanged(RULE, 25, generic).warnings().get(0).message().contains("type parameters"));
    }

    @Test
    void skipsWildcardImportsOutsideJavaBase() {
        String source = """
                import java.awt.*;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertTrue(outcome.warnings().get(0).message().contains("outside java.base"),
                outcome.warnings().get(0).message());
    }

    @Test
    void isSilentForClassesThatAreNotRunnablePrograms() {
        String source = "class Util {\n    int answer() {\n        return 42;\n    }\n}\n";
        ConversionOutcome outcome = convert(RULE, 25, source);
        assertTrue(outcome.changes().isEmpty());
        assertTrue(outcome.warnings().isEmpty());
        assertEquals(source, outcome.convertedCode());
    }

    @Test
    void doesNothingBelowJava25() {
        String source = """
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello");
                    }
                }
                """;
        ConversionOutcome outcome = convert(RULE, 21, source);
        assertTrue(outcome.changes().isEmpty());
        assertEquals(source, outcome.convertedCode());
    }
}
