package com.javamodernizer.support;

import com.javamodernizer.engine.ChangeRecord;
import com.javamodernizer.engine.ConversionOutcome;
import com.javamodernizer.engine.RuleRegistry;
import com.javamodernizer.engine.TransformationEngine;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared helpers for rule, engine and compile tests.
 */
public final class RuleTestSupport {

    private static final RuleRegistry REGISTRY = new RuleRegistry();
    private static final TransformationEngine ENGINE = new TransformationEngine(REGISTRY);
    private static final Pattern PUBLIC_TYPE = Pattern.compile(
            "\\bpublic\\s+(?:(?:final|abstract|sealed|non-sealed|static)\\s+)*(?:class|interface|enum|record)\\s+(\\w+)");

    private RuleTestSupport() {
    }

    public static RuleRegistry registry() {
        return REGISTRY;
    }

    public static ConversionOutcome convert(String ruleId, int targetVersion, String source) {
        return ENGINE.convert(source, targetVersion, Set.of(ruleId));
    }

    public static ConversionOutcome convertAll(int targetVersion, String source) {
        return ENGINE.convert(source, targetVersion, new LinkedHashSet<>(REGISTRY.ids()));
    }

    /** Converts with one rule and asserts there were no errors and at least one change. */
    public static ConversionOutcome convertOk(String ruleId, int targetVersion, String source) {
        ConversionOutcome outcome = convert(ruleId, targetVersion, source);
        assertTrue(outcome.errors().isEmpty(), () -> "Unexpected errors: " + outcome.errors());
        assertFalse(outcome.changes().isEmpty(), "Expected at least one change for rule " + ruleId
                + " but got output:\n" + outcome.convertedCode());
        return outcome;
    }

    /** Asserts the rule leaves the source completely untouched and reports no changes. */
    public static ConversionOutcome assertUnchanged(String ruleId, int targetVersion, String source) {
        ConversionOutcome outcome = convert(ruleId, targetVersion, source);
        assertTrue(outcome.errors().isEmpty(), () -> "Unexpected errors: " + outcome.errors());
        assertTrue(outcome.changes().isEmpty(), () -> "Expected no changes but got: " + outcome.changes());
        return outcome;
    }

    public static List<String> changedRules(ConversionOutcome outcome) {
        return outcome.changes().stream().map(ChangeRecord::rule).distinct().toList();
    }

    public static void assertCompiles(String source) {
        assertCompiles(source, 21);
    }

    /** Compiles {@code source} in memory with {@code javac --release release} and fails on any error. */
    public static void assertCompiles(String source, int release) {
        Path outputDir = createTempDirectory();
        try {
            compile(source, release, outputDir);
        } finally {
            deleteRecursively(outputDir);
        }
    }

    /**
     * Compiles {@code source}, loads {@code className} and invokes its no-argument
     * method {@code methodName} (instantiating the class when the method is not
     * static). Used to verify that a rewrite preserves runtime behavior.
     */
    public static Object invokeNoArgMethod(String className, String methodName, String source, int release) {
        Path outputDir = createTempDirectory();
        try {
            compile(source, release, outputDir);
            try (URLClassLoader loader = new URLClassLoader(new URL[]{outputDir.toUri().toURL()},
                    RuleTestSupport.class.getClassLoader())) {
                Class<?> type = Class.forName(className, true, loader);
                Method method = type.getDeclaredMethod(methodName);
                method.setAccessible(true);
                Object target = null;
                if (!Modifier.isStatic(method.getModifiers())) {
                    Constructor<?> constructor = type.getDeclaredConstructor();
                    constructor.setAccessible(true);
                    target = constructor.newInstance();
                }
                return method.invoke(target);
            }
        } catch (ReflectiveOperationException | IOException ex) {
            throw new AssertionError("Could not invoke " + className + "." + methodName + ": " + ex, ex);
        } finally {
            deleteRecursively(outputDir);
        }
    }

    private static Path createTempDirectory() {
        try {
            return Files.createTempDirectory("java-modernizer-compile-test");
        } catch (IOException ex) {
            throw new IllegalStateException("Could not create a temporary output directory", ex);
        }
    }

    private static void compile(String source, int release, Path outputDir) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "A JDK (not a JRE) is required to run the compile tests");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        String className = publicTypeName(source);
        JavaFileObject unit = new InMemorySource(className, source);
        List<String> options = List.of("--release", String.valueOf(release), "-d", outputDir.toString());
        boolean success;
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            JavaCompiler.CompilationTask task = compiler.getTask(null, fileManager, diagnostics, options, null, List.of(unit));
            success = Boolean.TRUE.equals(task.call());
        } catch (IOException ex) {
            throw new IllegalStateException("Could not close the compiler file manager", ex);
        }
        if (!success) {
            StringBuilder message = new StringBuilder("Converted source does not compile (--release " + release + "):\n");
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    message.append("  line ").append(diagnostic.getLineNumber()).append(": ")
                            .append(diagnostic.getMessage(Locale.ROOT)).append('\n');
                }
            }
            message.append("---- source ----\n").append(source);
            throw new AssertionError(message.toString());
        }
    }

    private static String publicTypeName(String source) {
        Matcher matcher = PUBLIC_TYPE.matcher(source);
        return matcher.find() ? matcher.group(1) : "Snippet";
    }

    private static void deleteRecursively(Path directory) {
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort cleanup
                }
            });
        } catch (IOException ignored) {
            // best effort cleanup
        }
    }

    private static final class InMemorySource extends SimpleJavaFileObject {

        private final String content;

        private InMemorySource(String className, String content) {
            super(URI.create("string:///" + className + Kind.SOURCE.extension), Kind.SOURCE);
            this.content = content;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return content;
        }
    }

    /** Collects all lines of a multi-line text block as a single string with '\n' separators. */
    public static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    public static List<String> warningMessages(ConversionOutcome outcome) {
        List<String> messages = new ArrayList<>();
        outcome.warnings().forEach(w -> messages.add(w.message()));
        return messages;
    }
}
