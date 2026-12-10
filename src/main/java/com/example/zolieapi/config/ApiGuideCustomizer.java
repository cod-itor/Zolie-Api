package com.example.zolieapi.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ApiGuideCustomizer implements OpenApiCustomizer {

    public static final String UNLISTED_GROUP = "Not in the guide yet";

    private static final String API_PREFIX = "/api/v1";
    private static final String ERROR_SCHEMA = "ErrorResponse";
    private static final String ANY_ERROR = "4XX";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String ID_PARAMETER = "id";

    private final ApiGuide guide;

    @Override
    public void customise(OpenAPI openApi) {
        openApi.getInfo().setDescription(guide.intro());
        openApi.getComponents().addSchemas(ERROR_SCHEMA, errorSchema());
        Map<String, Operation> unlisted = operationsByCall(openApi.getPaths());
        List<Tag> tags = new ArrayList<>();
        for (ApiGuide.Group group : guide.groups()) {
            tags.add(new Tag().name(group.name()).description(group.about()));
            for (ApiGuide.Endpoint endpoint : group.endpoints()) {
                Operation operation = unlisted.remove(endpoint.call());
                if (operation == null) {
                    log.warn("api-guide.yaml lists {} but the API has no such endpoint", endpoint.call());
                    continue;
                }
                operation.setSummary(endpoint.title());
                operation.setDescription(endpoint.about());
                operation.setTags(List.of(group.name()));
                describeParameters(operation, endpoint);
                operation.getResponses().addApiResponse(ANY_ERROR, errorResponse());
            }
        }
        unlisted.forEach((call, operation) -> {
            log.warn("{} is missing from api-guide.yaml", call);
            operation.setTags(List.of(UNLISTED_GROUP));
            operation.getResponses().addApiResponse(ANY_ERROR, errorResponse());
        });
        openApi.setTags(tags);
        openApi.setPaths(inGuideOrder(openApi.getPaths()));
    }

    private Map<String, Operation> operationsByCall(Paths paths) {
        Map<String, Operation> operations = new LinkedHashMap<>();
        paths.forEach((path, item) -> item.readOperationsMap().forEach((method, operation) ->
                operations.put(method.name() + " " + path.substring(API_PREFIX.length()), operation)));
        return operations;
    }

    private void describeParameters(Operation operation, ApiGuide.Endpoint endpoint) {
        if (operation.getParameters() == null) {
            return;
        }
        for (Parameter parameter : operation.getParameters()) {
            if (parameter.getDescription() == null) {
                parameter.setDescription(parameterText(parameter.getName(), endpoint));
            }
        }
    }

    private String parameterText(String name, ApiGuide.Endpoint endpoint) {
        if (endpoint.params().containsKey(name)) {
            return endpoint.params().get(name);
        }
        if (ID_PARAMETER.equals(name)) {
            return guide.ids().get(resourceBeforeId(endpoint.path()));
        }
        return guide.parameters().get(name);
    }

    private String resourceBeforeId(String path) {
        String beforeId = path.substring(0, path.indexOf("/{" + ID_PARAMETER + "}"));
        return beforeId.substring(beforeId.lastIndexOf('/') + 1);
    }

    private Paths inGuideOrder(Paths paths) {
        Paths ordered = new Paths();
        for (String path : guide.pathOrder()) {
            PathItem item = paths.get(API_PREFIX + path);
            if (item != null) {
                ordered.addPathItem(API_PREFIX + path, OrderedPathItem.copyOf(item));
            }
        }
        paths.forEach((path, item) -> ordered.computeIfAbsent(path, key -> OrderedPathItem.copyOf(item)));
        ordered.setExtensions(paths.getExtensions());
        return ordered;
    }

    private ApiResponse errorResponse() {
        Schema<?> schema = new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA);
        return new ApiResponse()
                .description(guide.errors())
                .content(new Content().addMediaType(PROBLEM_JSON, new MediaType().schema(schema)));
    }

    private Schema<?> errorSchema() {
        return new ObjectSchema()
                .addProperty("status", new IntegerSchema().example(409))
                .addProperty("code", new StringSchema().example("USERNAME_TAKEN"))
                .addProperty("message", new StringSchema().example("This username is already taken."));
    }
}
