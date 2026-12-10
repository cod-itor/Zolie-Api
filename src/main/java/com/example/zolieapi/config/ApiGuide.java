package com.example.zolieapi.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

public record ApiGuide(String intro, String errors, Map<String, String> parameters, Map<String, String> ids,
                       List<Group> groups) {

    private static final String LOCATION = "api-guide.yaml";

    public record Group(String name, String about, List<Endpoint> endpoints) {

        List<String> paths() {
            return endpoints.stream().map(Endpoint::path).distinct().toList();
        }
    }

    public record Endpoint(String method, String path, String title, String about, Map<String, String> params) {

        public String call() {
            return method + " " + path;
        }
    }

    public static ApiGuide load() {
        try (InputStream source = new ClassPathResource(LOCATION).getInputStream()) {
            Map<String, Object> root = new Yaml().load(source);
            return new ApiGuide(
                    text(root, "intro"),
                    text(root, "errors"),
                    texts(root, "parameters"),
                    texts(root, "ids"),
                    items(root, "groups").stream().map(ApiGuide::group).toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public List<String> pathOrder() {
        Map<String, Integer> firstSeen = new LinkedHashMap<>();
        Map<String, Set<String>> laterPaths = new HashMap<>();
        Map<String, Integer> waitingFor = new HashMap<>();
        for (Group group : groups) {
            List<String> paths = group.paths();
            paths.forEach(path -> firstSeen.putIfAbsent(path, firstSeen.size()));
            for (int i = 1; i < paths.size(); i++) {
                if (laterPaths.computeIfAbsent(paths.get(i - 1), key -> new HashSet<>()).add(paths.get(i))) {
                    waitingFor.merge(paths.get(i), 1, Integer::sum);
                }
            }
        }
        PriorityQueue<String> ready = new PriorityQueue<>(Comparator.comparing(firstSeen::get));
        firstSeen.keySet().stream().filter(path -> !waitingFor.containsKey(path)).forEach(ready::add);
        List<String> ordered = new ArrayList<>();
        while (!ready.isEmpty()) {
            String path = ready.poll();
            ordered.add(path);
            for (String later : laterPaths.getOrDefault(path, Set.of())) {
                if (waitingFor.merge(later, -1, Integer::sum) == 0) {
                    ready.add(later);
                }
            }
        }
        firstSeen.keySet().stream().filter(path -> !ordered.contains(path)).forEach(ordered::add);
        return ordered;
    }

    private static Group group(Map<String, Object> source) {
        return new Group(
                text(source, "name"),
                text(source, "about"),
                items(source, "endpoints").stream().map(ApiGuide::endpoint).toList());
    }

    private static Endpoint endpoint(Map<String, Object> source) {
        String[] call = text(source, "call").split(" ", 2);
        return new Endpoint(call[0], call[1], text(source, "title"), text(source, "about"), texts(source, "params"));
    }

    private static String text(Map<String, Object> source, String key) {
        Object value = source.get(key);
        return value == null ? "" : value.toString().strip();
    }

    private static Map<String, String> texts(Map<String, Object> source, String key) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source.get(key) instanceof Map<?, ?> values) {
            values.forEach((name, value) -> result.put(name.toString(), value.toString().strip()));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> source, String key) {
        return source.get(key) instanceof List<?> values ? (List<Map<String, Object>>) values : List.of();
    }
}
