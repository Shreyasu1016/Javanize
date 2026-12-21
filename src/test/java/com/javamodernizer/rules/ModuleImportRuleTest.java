package com.javamodernizer.rules;

import com.javamodernizer.engine.ConversionOutcome;
import org.junit.jupiter.api.Test;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static com.javamodernizer.support.RuleTestSupport.assertUnchanged;
import static com.javamodernizer.support.RuleTestSupport.convertOk;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModuleImportRuleTest {

    private static final String RULE = "module-imports";

    @Test
    void replacesAGroupOfJavaBaseWildcardImports() {
        String source = """
                import java.util.*;
                import java.io.*;
                import java.util.stream.*;

                class Demo {
                    Stream<String> names = new ArrayList<String>().stream();
                }
                """;
        ConversionOutcome outcome = convertOk(RULE, 25, source);
        String code = outcome.convertedCode();
        assertTrue(code.contains("import module java.base;"), code);
        assertFalse(code.contains("import java.util.*;"), code);
        assertFalse(code.contains("import java.io.*;"), code);
        assertFalse(code.contains("import java.util.stream.*;"), code);
        assertCompiles(code, 25);
    }

    @Test
    void keepsASingleWildcardImport() {
        String source = """
                import java.util.*;

                class Demo {
                    List<String> names;
                }
                """;
        assertUnchanged(RULE, 25, source);
    }

    @Test
    void doesNotTouchAnExistingModuleImport() {
        String source = """
                import module java.base;

                class Demo {
                    List<String> names;
                }
                """;
        assertUnchanged(RULE, 25, source);
    }

    @Test
    void warnsWhenAnotherWildcardImportRemains() {
        String source = """
                import java.util.*;
                import java.io.*;
                import java.awt.*;

                class Demo {
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("ambiguity"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenAUsedNameExistsInTwoJavaBasePackages() {
        String source = """
                import java.util.*;
                import java.net.*;

                class Demo {
                    Proxy proxy;
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("Proxy"), outcome.warnings().get(0).message());
    }

    @Test
    void warnsWhenAReplacedImportCarriesAComment() {
        String source = """
                import java.util.*; // utilities
                import java.io.*;

                class Demo {
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 25, source);
        assertEquals(1, outcome.warnings().size());
        assertTrue(outcome.warnings().get(0).message().contains("comment"), outcome.warnings().get(0).message());
    }

    @Test
    void doesNothingBelowJava25() {
        String source = """
                import java.util.*;
                import java.io.*;

                class Demo {
                }
                """;
        ConversionOutcome outcome = assertUnchanged(RULE, 21, source);
        assertTrue(outcome.warnings().isEmpty());
    }
}
