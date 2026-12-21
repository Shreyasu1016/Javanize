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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end tests for {@code POST /convert-project} (MockMvc, full Spring
 * context): per-file conversion, per-file error isolation and request limits.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConvertProjectApiIntegrationTest {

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

            class Collections {
                List<String> names() {
                    return Collections.unmodifiableList(Arrays.asList("a", "b"));
                }
            }
            """;

    private static final String BROKEN = "class Broken {\n    void run( {\n}\n";

    private static final AtomicInteger IP_COUNTER = new AtomicInteger();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static String nextIp() {
        int n = IP_COUNTER.incrementAndGet();
        return "10.88." + (n / 250) + "." + (n % 250 + 1);
    }

    private MockHttpServletRequestBuilder projectJson(String body) {
        return post("/convert-project")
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

    private static Map<String, Object> file(String path, String code) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("path", path);
        entry.put("code", code);
        return entry;
    }

    @Test
    void convertsTwoFilesIndependentlyAndSummarizes() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(
                file("src/main/java/Demo.java", ANONYMOUS_RUNNABLE),
                file("src/main/java/Collections.java", LEGACY_COLLECTIONS)));
        request.put("targetVersion", 21);
        request.put("enabledRules", List.of("anonymous-to-lambda", "collection-factory"));

        MvcResult result = mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("X-RateLimit-Limit", "30"))
                .andExpect(jsonPath("$.files.length()").value(2))
                .andExpect(jsonPath("$.files[0].path").value("src/main/java/Demo.java"))
                .andExpect(jsonPath("$.files[0].errors").isEmpty())
                .andExpect(jsonPath("$.files[1].path").value("src/main/java/Collections.java"))
                .andExpect(jsonPath("$.files[1].errors").isEmpty())
                .andExpect(jsonPath("$.summary.fileCount").value(2))
                .andExpect(jsonPath("$.summary.convertedFileCount").value(2))
                .andExpect(jsonPath("$.summary.failedFileCount").value(0))
                .andExpect(jsonPath("$.summary.totalChanges").value(2))
                .andExpect(jsonPath("$.summary.totalWarnings").value(0))
                .andExpect(jsonPath("$.summary.totalErrors").value(0))
                .andReturn();

        JsonNode json = readJson(result);
        String first = json.get("files").get(0).get("convertedCode").asText();
        String second = json.get("files").get(1).get("convertedCode").asText();
        assertTrue(first.contains("Runnable r = () -> System.out.println(\"hi\");"), first);
        assertFalse(first.contains("new Runnable()"), first);
        assertTrue(second.contains("List.of(\"a\", \"b\")"), second);
        assertEquals("anonymous-to-lambda", json.get("files").get(0).get("changes").get(0).get("rule").asText());
        assertEquals("collection-factory", json.get("files").get(1).get("changes").get(0).get("rule").asText());
    }

    @Test
    void parseFailureIsIsolatedToItsFile() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(
                file("Good.java", ANONYMOUS_RUNNABLE),
                file("Broken.java", BROKEN)));
        request.put("targetVersion", 17);

        MvcResult result = mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files.length()").value(2))
                .andExpect(jsonPath("$.files[0].errors").isEmpty())
                .andExpect(jsonPath("$.files[1].path").value("Broken.java"))
                .andExpect(jsonPath("$.files[1].convertedCode").value(""))
                .andExpect(jsonPath("$.files[1].errors").isNotEmpty())
                .andExpect(jsonPath("$.files[1].errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.files[1].errors[0].line").isNumber())
                .andExpect(jsonPath("$.summary.convertedFileCount").value(1))
                .andExpect(jsonPath("$.summary.failedFileCount").value(1))
                .andExpect(jsonPath("$.summary.totalErrors").value(1))
                .andReturn();

        String good = readJson(result).get("files").get(0).get("convertedCode").asText();
        assertTrue(good.contains("Runnable r = () ->"), good);
    }

    @Test
    void blankOrMissingCodeIsReportedPerFile() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(
                file("Blank.java", "   \n\t  "),
                file("NoCode.java", null)));
        request.put("targetVersion", 17);

        mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.files[0].convertedCode").value(""))
                .andExpect(jsonPath("$.files[0].errors[0].message").value("No Java code was provided."))
                .andExpect(jsonPath("$.files[1].convertedCode").value(""))
                .andExpect(jsonPath("$.files[1].errors[0].message").value(
                        "Field 'code' is required and must contain Java source text."))
                .andExpect(jsonPath("$.summary.failedFileCount").value(2))
                .andExpect(jsonPath("$.summary.totalErrors").value(2));
    }

    @Test
    void missingTargetVersionReturns400() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(file("A.java", "class A {}")));

        mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Field 'targetVersion' is required and must be one of 8, 11, 17, 21, 22, 23, 24 or 25."));
    }

    @Test
    void unsupportedTargetVersionReturns400() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(file("A.java", "class A {}")));
        request.put("targetVersion", 9);

        mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Field 'targetVersion' is required and must be one of 8, 11, 17, 21, 22, 23, 24 or 25."));
    }

    @Test
    void emptyOrMissingFileListReturns400() throws Exception {
        Map<String, Object> empty = new HashMap<>();
        empty.put("files", List.of());
        empty.put("targetVersion", 17);
        mockMvc.perform(projectJson(body(empty)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Field 'files' is required and must contain at least one {path, code} entry."));

        Map<String, Object> missing = new HashMap<>();
        missing.put("targetVersion", 17);
        mockMvc.perform(projectJson(body(missing)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Field 'files' is required and must contain at least one {path, code} entry."));
    }

    @Test
    void unknownRuleIdReturns400ListingValidIds() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(file("A.java", "class A {}")));
        request.put("targetVersion", 17);
        request.put("enabledRules", List.of("anonymous-to-lambda", "make-it-fast"));

        MvcResult result = mockMvc.perform(projectJson(body(request)))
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
    void oversizedTotalInputReturns413() throws Exception {
        String big = "class Big {\n    // " + "x".repeat(600_000) + "\n}\n";
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(
                file("Big1.java", big),
                file("Big2.java", big)));
        request.put("targetVersion", 17);

        MvcResult result = mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.changes").isEmpty())
                .andExpect(jsonPath("$.warnings").isEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andReturn();

        String message = readJson(result).get("errors").get(0).get("message").asText();
        assertTrue(message.contains("too large"), message);
        assertTrue(message.contains("1048576"), message);
    }

    @Test
    void duplicatePathsReturn400() throws Exception {
        Map<String, Object> request = new HashMap<>();
        request.put("files", List.of(
                file("Same.java", "class A {}"),
                file("Same.java", "class B {}")));
        request.put("targetVersion", 17);

        mockMvc.perform(projectJson(body(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        "Duplicate file path: 'Same.java'. Every entry must have a unique path."));
    }

    @Test
    void malformedJsonReturns400WithJsonErrorBody() throws Exception {
        mockMvc.perform(projectJson("{not valid json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.convertedCode").value(""))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
    }
}
