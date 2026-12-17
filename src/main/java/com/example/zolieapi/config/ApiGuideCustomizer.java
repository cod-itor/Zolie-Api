package com.example.zolieapi.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.servers.Server;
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

    public static final String API_PREFIX = "/api/v1";
    public static final String UNLISTED_GROUP = "Other";

    private final ApiGuide guide;

    @Override
    public void customise(OpenAPI openApi) {
        Map<String, Operation> unlisted = operationsByCall(openApi.getPaths());
        List<Tag> tags = new ArrayList<>();
        for (ApiGuide.Group group : guide.groups()) {
            tags.add(new Tag().name(group.name()));
            for (ApiGuide.Endpoint endpoint : group.endpoints()) {
                Operation operation = unlisted.remove(endpoint.call());
                if (operation == null) {
                    log.warn("api-guide.yaml lists {} but the API has no such endpoint", endpoint.call());
                    continue;
                }
                operation.setSummary(endpoint.title());
                operation.setTags(List.of(group.name()));
            }
        }
        unlisted.forEach((call, operation) -> {
            log.warn("{} is missing from api-guide.yaml", call);
            operation.setTags(List.of(UNLISTED_GROUP));
        });
        openApi.setTags(tags);
        openApi.setServers(List.of(new Server().url(API_PREFIX)));
        openApi.setPaths(inGuideOrder(openApi.getPaths()));
    }

    private Map<String, Operation> operationsByCall(Paths paths) {
        Map<String, Operation> operations = new LinkedHashMap<>();
        paths.forEach((path, item) -> item.readOperationsMap().forEach((method, operation) ->
                operations.put(method.name() + " " + withoutPrefix(path), operation)));
        return operations;
    }

    private Paths inGuideOrder(Paths paths) {
        Map<String, PathItem> byShortPath = new LinkedHashMap<>();
        paths.forEach((path, item) -> byShortPath.put(withoutPrefix(path), item));
        Paths ordered = new Paths();
        for (String path : guide.pathOrder()) {
            PathItem item = byShortPath.remove(path);
            if (item != null) {
                ordered.addPathItem(path, OrderedPathItem.copyOf(item));
            }
        }
        byShortPath.forEach((path, item) -> ordered.addPathItem(path, OrderedPathItem.copyOf(item)));
        ordered.setExtensions(paths.getExtensions());
        return ordered;
    }

    private String withoutPrefix(String path) {
        return path.startsWith(API_PREFIX) ? path.substring(API_PREFIX.length()) : path;
    }
}
