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

public record ApiGuide(List<Group> groups) {

    private static final String LOCATION = "api-guide.yaml";

    public record Group(String name, List<Endpoint> endpoints) {

        List<String> paths() {
            return endpoints.stream().map(Endpoint::path).distinct().toList();
        }
    }

    public record Endpoint(String method, String path, String title) {

        public String call() {
            return method + " " + path;
        }
    }

    public static ApiGuide load() {
        try (InputStream source = new ClassPathResource(LOCATION).getInputStream()) {
            Map<String, Map<String, String>> root = new Yaml().load(source);
            List<Group> groups = new ArrayList<>();
            root.forEach((name, endpoints) -> groups.add(new Group(name, endpoints.entrySet().stream()
                    .map(entry -> endpoint(entry.getKey(), entry.getValue()))
                    .toList())));
            return new ApiGuide(groups);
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

    private static Endpoint endpoint(String call, String title) {
        String[] parts = call.split(" ", 2);
        return new Endpoint(parts[0], parts[1], title.strip());
    }
}
