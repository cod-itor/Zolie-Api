package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.example.zolieapi.config.ApiGuide;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiDocsTest {

    private static final String API = "/api/v1";
    private static final String SCHEMA_PREFIX = "#/components/schemas/";
    private static final int LONGEST_TITLE = 45;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApiGuide guide;

    private String document;

    @BeforeAll
    void loadDocument() throws Exception {
        document = mockMvc.perform(get("/v3/api-docs"))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void everySchemaReferenceInTheApiDocumentExists() {
        Map<String, Object> schemas = JsonPath.read(document, "$.components.schemas");
        List<String> references = JsonPath.read(document, "$..['$ref']");

        assertThat(references).isNotEmpty();
        assertThat(references)
                .filteredOn(reference -> reference.startsWith(SCHEMA_PREFIX))
                .allSatisfy(reference -> assertThat(schemas).containsKey(reference.substring(SCHEMA_PREFIX.length())));
    }

    @Test
    void swaggerShowsEveryEndpointInTheGroupAndOrderOfTheGuide() {
        Map<String, List<String>> expected = new LinkedHashMap<>();
        guide.groups().forEach(group ->
                expected.put(group.name(), group.endpoints().stream().map(ApiGuide.Endpoint::call).toList()));

        List<String> groupNames = JsonPath.read(document, "$.tags[*].name");

        assertThat(groupNames).containsExactlyElementsOf(expected.keySet());
        assertThat(shownEndpoints()).isEqualTo(expected);
    }

    @Test
    void everyEndpointHasAShortNameAndADescription() {
        List<String> names = JsonPath.read(document, "$.paths.*.*.summary");
        List<String> descriptions = JsonPath.read(document, "$.paths.*.*.description");
        int endpoints = guide.groups().stream().mapToInt(group -> group.endpoints().size()).sum();

        assertThat(names).hasSize(endpoints).allSatisfy(name -> assertThat(name).isNotBlank().hasSizeLessThanOrEqualTo(LONGEST_TITLE));
        assertThat(descriptions).hasSize(endpoints).allSatisfy(description -> assertThat(description).isNotBlank());
    }

    @Test
    void everyParameterIsExplained() {
        List<Map<String, Object>> parameters = JsonPath.read(document, "$.paths.*.*.parameters[*]");

        assertThat(parameters).isNotEmpty().allSatisfy(parameter ->
                assertThat(parameter.get("description")).as("parameter %s", parameter.get("name")).isNotNull());
    }

    private Map<String, List<String>> shownEndpoints() {
        Map<String, Map<String, Object>> paths = JsonPath.read(document, "$.paths");
        Map<String, List<String>> shown = new LinkedHashMap<>();
        paths.forEach((path, item) -> item.forEach((method, value) -> {
            if (value instanceof Map<?, ?> operation && operation.get("tags") instanceof List<?> tags) {
                shown.computeIfAbsent(tags.getFirst().toString(), key -> new ArrayList<>())
                        .add(method.toUpperCase() + " " + path.substring(API.length()));
            }
        }));
        return shown;
    }
}
