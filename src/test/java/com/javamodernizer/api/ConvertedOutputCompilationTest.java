package com.javamodernizer.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.javamodernizer.support.RuleTestSupport.assertCompiles;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sends one comprehensive legacy source file through {@code POST /convert} for
 * every supported target version and verifies with {@code javax.tools.JavaCompiler}
 * that the converted output compiles at exactly that Java release.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConvertedOutputCompilationTest {

    private static final String LEGACY_SOURCE = """
            import java.io.BufferedReader;
            import java.io.FileReader;
            import java.io.IOException;
            import java.text.SimpleDateFormat;
            import java.util.ArrayList;
            import java.util.Arrays;
            import java.util.Collections;
            import java.util.Date;
            import java.util.HashMap;
            import java.util.HashSet;
            import java.util.Iterator;
            import java.util.List;
            import java.util.Map;
            import java.util.Set;
            import java.util.function.Function;

            public class LegacyReport {

                public static class Person {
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

                public String readFirstLine(String path) throws IOException {
                    BufferedReader reader = new BufferedReader(new FileReader(path));
                    try {
                        return reader.readLine();
                    } finally {
                        reader.close();
                    }
                }

                public int sum(int[] values) {
                    int total = 0;
                    for (int i = 0; i < values.length; i++) {
                        total += values[i];
                    }
                    return total;
                }

                public List<String> activeNames(List<String> names) {
                    List<String> result = new ArrayList<>();
                    for (String name : names) {
                        if (name.startsWith("A")) {
                            result.add(name.toUpperCase());
                        }
                    }
                    return result;
                }

                public void removeEmpty(List<String> names) {
                    Iterator<String> it = names.iterator();
                    while (it.hasNext()) {
                        String name = it.next();
                        if (name.isEmpty()) {
                            it.remove();
                        }
                    }
                }

                public String describe(Object obj) {
                    if (obj instanceof String) {
                        String s = (String) obj;
                        return s.trim();
                    }
                    return "unknown";
                }

                public String dayName(int day) {
                    String result;
                    switch (day) {
                        case 1:
                            result = "Mon";
                            break;
                        case 2:
                        case 3:
                            result = "Tue/Wed";
                            break;
                        default:
                            result = "Other";
                    }
                    return result;
                }

                public String csv(String a, String b, String c) {
                    return a + ", " + b + ", " + c;
                }

                public String greeting(String name, int age) {
                    return "Hello " + name + ", age " + age;
                }

                public String json() {
                    return "{\\n"
                            + "  \\"ok\\": true\\n"
                            + "}";
                }

                public void legacyCollections() {
                    Map<String, String> labels = new HashMap<String, String>();
                    labels.put("a", "b");
                    List<String> a = Collections.unmodifiableList(Arrays.asList("x", "y", "z"));
                    Set<String> b = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("a", "b")));
                    Map<String, Integer> c = Collections.unmodifiableMap(new HashMap<String, Integer>() {{
                        put("one", 1);
                        put("two", 2);
                    }});
                    Runnable r = new Runnable() {
                        @Override
                        public void run() {
                            System.out.println(a.size() + b.size() + c.size() + labels.size());
                        }
                    };
                    r.run();
                }

                public void handle() {
                    try {
                        System.out.println("work");
                    } catch (IllegalArgumentException e) {
                        System.out.println("failed");
                    } catch (IllegalStateException e) {
                        System.out.println("failed");
                    }
                }

                public void lambdas(List<String> names) {
                    names.forEach(s -> System.out.println(s));
                    Function<String, Integer> length = s -> s.length();
                    System.out.println(length.apply("abc"));
                }

                public Date now() {
                    return new Date();
                }

                public SimpleDateFormat format() {
                    return new SimpleDateFormat("yyyy-MM-dd");
                }
            }
            """;

    /** Rules that existed before Java 22-25 support was added. */
    private static final List<String> OLD_RULE_IDS = List.of(
            "anonymous-to-lambda", "lambda-to-method-reference", "diamond-operator", "try-with-resources",
            "enhanced-for", "iterator-for-each", "collection-factory", "stream-pipeline", "text-block",
            "string-join-formatted", "switch-expression", "instanceof-pattern", "record-class", "multi-catch",
            "var-local", "java-time");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private JsonNode convert(int targetVersion, String ip) throws Exception {
        return convert(targetVersion, ip, null);
    }

    private JsonNode convert(int targetVersion, String ip, List<String> enabledRules) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("code", LEGACY_SOURCE);
        payload.put("targetVersion", targetVersion);
        if (enabledRules != null) {
            payload.put("enabledRules", enabledRules);
        }
        String request = objectMapper.writeValueAsString(payload);
        MvcResult result = mockMvc.perform(post("/convert")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void allRulesOutputCompilesAtJava8() throws Exception {
        JsonNode json = convert(8, "198.51.100.8");
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 8);

        // Java 8 syntax rewrites ran ...
        assertTrue(converted.contains("reader.close()") || !converted.contains("finally"), converted);
        assertTrue(converted.contains("for (int item : values)"), converted);
        assertTrue(converted.contains("names.stream()"), converted);
        assertTrue(converted.contains("names.removeIf("), converted);
        assertTrue(converted.contains("String.join(\", \", a, b, c)"), converted);
        assertTrue(converted.contains("Collectors.toList()"), converted);
        // ... but newer syntax was gated by the target version.
        assertFalse(converted.contains("List.of("), converted);
        assertFalse(converted.contains("record Person"), converted);
        assertFalse(converted.contains("var "), converted);
        assertFalse(converted.contains("instanceof String s"), converted);
        assertFalse(converted.contains("\"\"\""), converted);
        assertFalse(converted.contains("= switch ("), converted);
        assertFalse(converted.contains("case 1 ->"), converted);
        assertFalse(converted.contains("formatted("), converted);
        assertFalse(converted.contains("HashMap<String, String>"), converted);
        // Pure literal concatenations are not turned into String.join on old targets.
        assertFalse(converted.contains("String.join(\"  "), converted);
        assertTrue(converted.contains("return \"{\\n\""), converted);
    }

    @Test
    void allRulesOutputCompilesAtJava11() throws Exception {
        JsonNode json = convert(11, "198.51.100.11");
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 11);

        assertTrue(converted.contains("List.of(\"x\", \"y\", \"z\")"), converted);
        assertTrue(converted.contains("Set.of(\"a\", \"b\")"), converted);
        assertTrue(converted.contains("Map.of(\"one\", 1, \"two\", 2)"), converted);
        assertTrue(converted.contains("var "), converted);
        // Still gated at Java 11:
        assertFalse(converted.contains("record Person"), converted);
        assertFalse(converted.contains("instanceof String s"), converted);
        assertFalse(converted.contains("\"\"\""), converted);
        assertFalse(converted.contains("-> \"Mon\""), converted);
    }

    @Test
    void allRulesOutputCompilesAtJava17() throws Exception {
        JsonNode json = convert(17, "198.51.100.17");
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 17);

        assertTrue(converted.contains("record Person(String name, int age)"), converted);
        assertTrue(converted.contains("instanceof String s"), converted);
        assertTrue(converted.contains("\"\"\""), converted);
        assertTrue(converted.contains("case 1 -> \"Mon\";"), converted);
        assertTrue(converted.contains(".formatted(name, age)"), converted);
        assertTrue(converted.contains("catch (IllegalArgumentException | IllegalStateException e)"), converted);
        assertTrue(converted.contains("() -> System.out.println("), converted);
        assertTrue(converted.contains("::"), converted);
        assertTrue(converted.contains("var "), converted);
    }

    @Test
    void allRulesOutputCompilesAtJava21AndReportsEveryRule() throws Exception {
        JsonNode json = convert(21, "198.51.100.21");
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 21);

        Set<String> changedRules = new HashSet<>();
        for (JsonNode change : json.get("changes")) {
            changedRules.add(change.get("rule").asText());
            assertFalse(change.get("ruleName").asText().isBlank());
            assertTrue(change.get("line").asInt() > 0, "line should be positive: " + change);
            assertFalse(change.get("description").asText().isBlank());
        }
        List<String> expected = List.of("anonymous-to-lambda", "lambda-to-method-reference", "diamond-operator",
                "try-with-resources", "enhanced-for", "iterator-for-each", "collection-factory", "stream-pipeline",
                "text-block", "string-join-formatted", "switch-expression", "instanceof-pattern", "record-class",
                "multi-catch", "var-local");
        for (String rule : expected) {
            assertTrue(changedRules.contains(rule), "expected a change from rule '" + rule + "' but got " + changedRules);
        }
        // The java-time rule only produces warnings, never changes.
        assertFalse(changedRules.contains("java-time"), changedRules.toString());
        Set<String> warnedRules = new HashSet<>();
        for (JsonNode warning : json.get("warnings")) {
            warnedRules.add(warning.get("rule").asText());
            assertFalse(warning.get("message").asText().isBlank());
            assertTrue(warning.get("line").asInt() > 0);
        }
        assertTrue(warnedRules.contains("java-time"), "expected java.time suggestions, got " + warnedRules);
        // Rules introduced for Java 22+ must stay gated at target 21 (the Java 21
        // sequenced-collections rule is enabled but has nothing to rewrite here).
        for (String rule : List.of("unnamed-variables", "module-imports", "io-methods", "markdown-doc-comments",
                "flexible-constructor", "scoped-value", "compact-source-file", "sequenced-collections")) {
            assertFalse(changedRules.contains(rule), "rule '" + rule + "' must not fire at target 21: " + changedRules);
        }
    }

    @Test
    void allRulesOutputCompilesAtJava25() throws Exception {
        JsonNode json = convert(25, "198.51.100.25");
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 25);

        assertTrue(converted.contains("IO.println("), converted);
        assertTrue(converted.contains("catch (IllegalArgumentException | IllegalStateException _)"), converted);
    }

    @Test
    void newRulesDoNotChangeTheOutputOfTargets8To21() throws Exception {
        // The very same file converted with the 16 original rules and with all 24
        // rules must produce byte-identical output on the old targets: the new
        // rules are version-gated and the Java 21 rule finds nothing here.
        int ip = 30;
        for (int version : new int[]{8, 11, 17, 21}) {
            JsonNode all = convert(version, "198.51.100." + ip++);
            JsonNode old = convert(version, "198.51.100." + ip++, OLD_RULE_IDS);
            assertEquals(old.get("convertedCode").asText(), all.get("convertedCode").asText(),
                    "target " + version + " output changed after adding the Java 22-25 rules");
        }
    }

    @Test
    void convertedOutputKeepsRuntimeBehavior() throws Exception {
        // A small program that exercises several rewrites at once, executed before
        // and after conversion to prove the runtime output is identical.
        String source = """
                import java.util.ArrayList;
                import java.util.Arrays;
                import java.util.Collections;
                import java.util.List;

                public class BehaviorDemo {
                    public static String run() {
                        List<String> names = new ArrayList<>(Arrays.asList("Ada", "Alan", "Grace"));
                        StringBuilder out = new StringBuilder();
                        for (int i = 0; i < names.size(); i++) {
                            out.append(names.get(i)).append(';');
                        }
                        List<String> active = new ArrayList<>();
                        for (String name : names) {
                            if (name.startsWith("A")) {
                                active.add(name.toUpperCase());
                            }
                        }
                        out.append(active);
                        List<String> fixed = Collections.unmodifiableList(Arrays.asList("x", "y"));
                        out.append(fixed);
                        String csv = "a" + ", " + "b" + ", " + "c";
                        out.append(csv);
                        return out.toString();
                    }
                }
                """;
        String request = objectMapper.writeValueAsString(Map.of("code", source, "targetVersion", 21));
        MvcResult result = mockMvc.perform(post("/convert")
                        .header("X-Forwarded-For", "198.51.100.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue(json.get("errors").isEmpty(), json.toString());
        String converted = json.get("convertedCode").asText();
        assertCompiles(converted, 21);

        Object before = com.javamodernizer.support.RuleTestSupport.invokeNoArgMethod("BehaviorDemo", "run", source, 21);
        Object after = com.javamodernizer.support.RuleTestSupport.invokeNoArgMethod("BehaviorDemo", "run", converted, 21);
        assertEquals(before, after);
        assertEquals("Ada;Alan;Grace;[ADA, ALAN][x, y]a, b, c", after);
    }
}
