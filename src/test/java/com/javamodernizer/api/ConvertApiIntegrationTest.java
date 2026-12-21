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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests for the HTTP layer (MockMvc, full Spring context).
 * <p>
 * The rate limiter runs with a capacity of 5 per window. Each test uses its own
 * {@code X-Forwarded-For} address so that the limiter state never leaks between
 * tests; {@link #rateLimitReturns429WithRetryAfterAndJsonBody()} deliberately
 * exhausts one address.
 */
@SpringBootTest(properties = {
        "app.rate-limit.capacity=5",
        "app.rate-limit.window-seconds=60"
})
@AutoConfigureMockMvc
class ConvertApiIntegrationTest {

    private static final String ANONYMOUS_RUNNABLE = """
            class Demo {
                Runnable r = new Runnable() {
                    @Override
                    public void run() {
                        System.out.println("hi");
                    }
                };
            }
            """;

    private static final String LEGACY_COLLECTIONS = """
            import java.util.Arrays;
            import java.util.Collections;
            import java.util.List;

            class Demo {
                List<String> names() {
                    return Collections.unmodifiableList(Arrays.asList("a", "b"));
                }
            }
            """;

    private static final AtomicInteger IP_COUNTER = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static String nextIp() {
        int n = IP_COUNTER.incrementAndGet();
        return "10.77." + (n / 250) + "." + (n % 250 + 1);
    }

    private MockHttpServletRequestBuilder convertJson(String body) {
        return post("/convert")
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private String body(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------
    // Successful conversions
    // ------------------------------------------------------------------

    @Test
    void convertsSourceAndReturnsChangeRecords() throws Exception {
        String request = body(Map.of(
                "code", ANONYMOUS_RUNNABLE,
                "targetVersion", 17,
                "enabledRules", List.of("anonymous-to-lambda")));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.changes.length()").value(1))
                .andExpect(jsonPath("$.changes[0].rule").value("anonymous-to-lambda"))
                .andExpect(jsonPath("$.changes[0].ruleName").isNotEmpty())
                .andExpect(jsonPath("$.changes[0].line").value(2))
                .andExpect(jsonPath("$.changes[0].description").isNotEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        String converted = json.get("convertedCode").asText();
        assertTrue(converted.contains("Runnable r = () -> System.out.println(\"hi\");"), converted);
        assertFalse(converted.contains("new Runnable()"), converted);
        assertTrue(json.get("changes").get(0).get("ruleName").asText().contains("Anonymous"));
    }

    @Test
    void omittedEnabledRulesRunsAllRulesCompatibleWithTargetVersion() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("code", LEGACY_COLLECTIONS);
        request.put("targetVersion", 21);

        MvcResult result = mockMvc.perform(convertJson(body(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        assertTrue(json.get("convertedCode").asText().contains("List.of(\"a\", \"b\")"),
                json.get("convertedCode").asText());
        assertEquals("collection-factory", json.get("changes").get(0).get("rule").asText());
    }

    @Test
    void targetVersionGatesRulesThatNeedNewerJava() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("code", LEGACY_COLLECTIONS);
        request.put("targetVersion", 8);

        MvcResult result = mockMvc.perform(convertJson(body(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        String converted = json.get("convertedCode").asText();
        assertTrue(converted.contains("Collections.unmodifiableList"), converted);
        assertFalse(converted.contains("List.of("), converted);
        assertTrue(json.get("changes").isEmpty());
    }

    @Test
    void emptyEnabledRulesLeavesCodeUnchanged() throws Exception {
        String request = body(Map.of(
                "code", ANONYMOUS_RUNNABLE,
                "targetVersion", 21,
                "enabledRules", List.of()));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        assertEquals(ANONYMOUS_RUNNABLE, json.get("convertedCode").asText());
    }

    @Test
    void suggestionOnlyRuleReportsWarningsWithoutChangingCode() throws Exception {
        String source = """
                import java.util.Date;

                class Demo {
                    Date now() {
                        return new Date();
                    }
                }
                """;
        String request = body(Map.of(
                "code", source,
                "targetVersion", 21,
                "enabledRules", List.of("java-time")));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.warnings[0].rule").value("java-time"))
                .andExpect(jsonPath("$.warnings[0].line").isNumber())
                .andExpect(jsonPath("$.warnings[0].message").isNotEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        assertEquals(source, json.get("convertedCode").asText());
        assertTrue(json.get("warnings").get(0).get("message").asText().contains("java.time"));
    }

    // ------------------------------------------------------------------
    // Parse failures are HTTP 200 with structured errors
    // ------------------------------------------------------------------

    @Test
    void parseFailureReturns200WithEmptyCodeAndLineColumnErrors() throws Exception {
        String broken = "class Broken {\n    void run( {\n}\n";
        String request = body(Map.of("code", broken, "targetVersion", 17));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.errors").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].line").isNumber())
                .andExpect(jsonPath("$.errors[0].column").isNumber())
                .andReturn();

        JsonNode error = readJson(result).get("errors").get(0);
        assertEquals(2, error.get("line").asInt(), "error should point at line 2: " + error);
        assertTrue(error.get("column").asInt() > 0);

        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(raw.contains("Exception"), "no stack trace or exception class names: " + raw);
        assertFalse(raw.contains("at com.javamodernizer"), raw);
    }

    // ------------------------------------------------------------------
    // Request validation: 400 / 413 with the same JSON body shape
    // ------------------------------------------------------------------

    @Test
    void oversizedInputReturns413WithJsonErrorBody() throws Exception {
        String huge = "class Big {\n    // " + "x".repeat(103_000) + "\n}\n";
        assertTrue(huge.getBytes(StandardCharsets.UTF_8).length > 102_400);
        String request = body(Map.of("code", huge, "targetVersion", 21));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].line").doesNotExist())
                .andReturn();

        JsonNode error = readJson(result).get("errors").get(0);
        String message = error.get("message").asText();
        assertTrue(message.contains("too large"), message);
        assertTrue(message.contains("102400"), message);
    }

    @Test
    void inputOfExactlyTheLimitIsAccepted() throws Exception {
        String prefix = "class Limit {\n    // ";
        String suffix = "\n}\n";
        int padding = 102_400 - (prefix + suffix).length();
        String code = prefix + "a".repeat(padding) + suffix;
        assertEquals(102_400, code.getBytes(StandardCharsets.UTF_8).length);

        mockMvc.perform(convertJson(body(Map.of("code", code, "targetVersion", 21))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    void unsupportedTargetVersionsReturn400() throws Exception {
        for (int version : new int[]{7, 9, 10, 18, 20, 26}) {
            String request = body(Map.of("code", ANONYMOUS_RUNNABLE, "targetVersion", version));
            mockMvc.perform(convertJson(request))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.convertedCode").value(""))
                    .andExpect(jsonPath("$.errors[0].message").value(
                            "Field 'targetVersion' is required and must be one of 8, 11, 17, 21, 22, 23, 24 or 25."));
        }
    }

    @Test
    void missingOrNonNumericTargetVersionReturns400() throws Exception {
        mockMvc.perform(convertJson("{\"code\": \"class A {}\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Field 'targetVersion' is required and must be one of 8, 11, 17, 21, 22, 23, 24 or 25."));

        mockMvc.perform(convertJson("{\"code\": \"class A {}\", \"targetVersion\": \"seventeen\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void missingOrBlankCodeReturns400() throws Exception {
        mockMvc.perform(convertJson("{\"targetVersion\": 17}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());

        mockMvc.perform(convertJson("{\"code\": \"   \\n\\t  \", \"targetVersion\": 17}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").value("No Java code was provided."));
    }

    @Test
    void unknownRuleIdReturns400ListingValidIds() throws Exception {
        String request = body(Map.of(
                "code", ANONYMOUS_RUNNABLE,
                "targetVersion", 21,
                "enabledRules", List.of("anonymous-to-lambda", "make-it-fast")));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andReturn();

        String message = readJson(result).get("errors").get(0).get("message").asText();
        assertTrue(message.contains("make-it-fast"), message);
        assertTrue(message.contains("anonymous-to-lambda"), message);
        assertTrue(message.contains("java-time"), message);
    }

    @Test
    void nullEntryInEnabledRulesReturns400() throws Exception {
        mockMvc.perform(convertJson("{\"code\": \"class A {}\", \"targetVersion\": 17, \"enabledRules\": [null]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Field 'enabledRules' must not contain null entries."));
    }

    @Test
    void malformedJsonReturns400WithJsonErrorBody() throws Exception {
        MvcResult result = mockMvc.perform(convertJson("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andReturn();

        String raw = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(raw.contains("JsonParseException"), raw);
        assertFalse(raw.contains("at com.fasterxml"), raw);
    }

    @Test
    void emptyRequestBodyReturns400() throws Exception {
        mockMvc.perform(convertJson(""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    @Test
    void wrongContentTypeReturns415WithJsonErrorBody() throws Exception {
        mockMvc.perform(post("/convert")
                        .header("X-Forwarded-For", nextIp())
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("class A {}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").value("Content-Type must be application/json."));
    }

    @Test
    void wrongMethodOnConvertReturns405WithJsonErrorBody() throws Exception {
        mockMvc.perform(get("/convert").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }

    // ------------------------------------------------------------------
    // Rate limiting
    // ------------------------------------------------------------------

    @Test
    void rateLimitReturns429WithRetryAfterAndJsonBody() throws Exception {
        String ip = "203.0.113.7";
        String request = body(Map.of("code", ANONYMOUS_RUNNABLE, "targetVersion", 17));

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/convert")
                            .header("X-Forwarded-For", ip)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(request))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-RateLimit-Limit", "5"))
                    .andExpect(header().string("X-RateLimit-Remaining", String.valueOf(4 - i)));
        }

        MvcResult limited = mockMvc.perform(post("/convert")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("X-RateLimit-Limit", "5"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andReturn();

        int retryAfter = Integer.parseInt(limited.getResponse().getHeader("Retry-After"));
        assertTrue(retryAfter >= 1 && retryAfter <= 60, "Retry-After should be within the 60s window: " + retryAfter);
        String message = readJson(limited).get("errors").get(0).get("message").asText();
        assertTrue(message.contains("Rate limit exceeded"), message);
        assertTrue(message.contains("5 conversions per 60 seconds"), message);

        // Another client address is not affected by the exhausted window.
        mockMvc.perform(post("/convert")
                        .header("X-Forwarded-For", "203.0.113.8")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", "4"));
    }

    // ------------------------------------------------------------------
    // Health, UI page and error pages
    // ------------------------------------------------------------------

    @Test
    void healthEndpointReportsUpAndRuleCount() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.application").value("java-modernizer"))
                .andExpect(jsonPath("$.version").value("1.0.0"))
                .andExpect(jsonPath("$.rules").value(24))
                .andExpect(jsonPath("$.timestamp").isNumber());
    }

    @Test
    void actuatorHealthEndpointIsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void indexPageServesTheOfflineUi() throws Exception {
        MvcResult result = mockMvc.perform(get("/").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andReturn();

        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("Java Modernizer"), "page title");
        assertTrue(html.contains("id=\"editor-old\""), "old Java editor");
        assertTrue(html.contains("id=\"editor-new\""), "modern Java editor");
        assertTrue(html.contains("id=\"convert-btn\""), "convert button");
        assertTrue(html.contains("id=\"target-version\""), "target version select");
        assertTrue(html.contains("/webjars/codemirror/5.62.2/lib/codemirror.js"), "local CodeMirror");
        assertFalse(html.contains("cdn."), "no CDN references");
        assertFalse(html.contains("https://"), "no external URLs in the page");
        // Every rule id appears as a toggleable checkbox.
        for (String ruleId : List.of("anonymous-to-lambda", "lambda-to-method-reference", "diamond-operator",
                "try-with-resources", "enhanced-for", "iterator-for-each", "collection-factory", "stream-pipeline",
                "text-block", "string-join-formatted", "switch-expression", "instanceof-pattern", "record-class",
                "multi-catch", "var-local", "java-time", "module-imports", "io-methods", "unnamed-variables",
                "sequenced-collections", "markdown-doc-comments", "flexible-constructor", "scoped-value",
                "compact-source-file")) {
            assertTrue(html.contains("value=\"" + ruleId + "\""), "missing rule checkbox: " + ruleId);
        }
        // Every supported target version is offered, defaulting to Java 25.
        for (String version : List.of("8", "11", "17", "21", "22", "23", "24", "25")) {
            assertTrue(html.contains("<option value=\"" + version + "\""), "missing target version: " + version);
        }
        assertTrue(html.contains("<option value=\"25\" selected>"), "Java 25 should be the default target");
        // Project mode: multi-file upload and ZIP download are wired in the UI.
        assertTrue(html.contains("id=\"files-panel\""), "project files panel");
        assertTrue(html.contains("id=\"files-list\""), "project file list");
        assertTrue(html.contains("/js/zip.js"), "local ZIP helper");
        assertTrue(html.contains("multiple"), "the upload input accepts several files");
    }

    @Test
    void convertsAtJava25IntoACompactSourceFile() throws Exception {
        String source = """
                import java.util.*;
                public class Main {
                    public static void main(String[] args) {
                        System.out.println("Hello, World!");
                    }
                }
                """;
        String request = body(Map.of("code", source, "targetVersion", 25));

        MvcResult result = mockMvc.perform(convertJson(request))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andReturn();

        JsonNode json = readJson(result);
        String converted = json.get("convertedCode").asText();
        assertTrue(converted.contains("void main()"), converted);
        assertTrue(converted.contains("IO.println(\"Hello, World!\")"), converted);
        assertFalse(converted.contains("class Main"), converted);
        assertFalse(converted.contains("import java.util.*"), converted);
        List<String> changedRules = new java.util.ArrayList<>();
        json.get("changes").forEach(change -> changedRules.add(change.get("rule").asText()));
        assertTrue(changedRules.contains("io-methods"), changedRules.toString());
        assertTrue(changedRules.contains("compact-source-file"), changedRules.toString());
    }

    @Test
    void unknownPageReturnsHtmlErrorPage() throws Exception {
        MvcResult result = mockMvc.perform(get("/no-such-page").accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andReturn();

        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("404"), html);
        assertTrue(html.contains("Java Modernizer"), html);
        assertFalse(html.contains("Whitelabel"), html);
    }

    @Test
    void unknownApiPathReturnsJsonErrorShape() throws Exception {
        mockMvc.perform(get("/api/does-not-exist").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").value("Resource not found."));
    }

    @Test
    void unexpectedContentTypeOnHealthStillUsesJson() throws Exception {
        MvcResult result = mockMvc.perform(get("/health").accept(MediaType.ALL))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = readJson(result);
        assertNotNull(json.get("status"));
        assertEquals("UP", json.get("status").asText());
    }
}
