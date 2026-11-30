package com.weave;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.stereotype.Controller;

/** 내부 HTTP 창구의 경로가 실제 상대 서비스 컨트롤러에 존재하는지 확인한다. */
class InternalApiPathContractTest {
    private static final Pattern CLIENT = Pattern.compile("\\b\\w+\\.(getOptional|getWithHeader|get|postNoContent|post)\\(\\s*\\\"([^\\\"]+)\\\"");
    private static final Pattern DIRECT_PATH = Pattern.compile("\\.path\\(\\\"(/internal/[^\\\"]+)\\\"");
    private static final Set<String> INTERNAL_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE");

    record Endpoint(String method, String path) {}
    record Violation(String owner, Endpoint endpoint) {}

    @Test
    @DisplayName("모든 내부 API 호출 경로가 상대 서비스에 제공된다")
    void everyInternalClientPathHasAControllerMapping() throws Exception {
        Path root = repositoryRoot();
        Set<Endpoint> provided = discoverProvidedEndpoints();
        List<Violation> violations = findMissingEndpoints(root, provided);
        List<Endpoint> called = discoverCalledEndpoints(root);
        Map<String, Long> moduleCounts = moduleCounts(root);
        System.out.printf("Internal API paths: provided=%d called=%d%n", provided.size(), called.size());
        System.out.println("Internal API paths by module: " + moduleCounts);
        assertTrue(called.size() >= 50, "내부 API 호출 경로 추출 수가 너무 적습니다: " + called.size());
        for (String module : List.of("billing-service", "project-service", "change-service", "identity-service", "shared-lib")) {
            assertTrue(moduleCounts.getOrDefault(module, 0L) > 0, module + " 내부 API 호출이 추출되지 않았습니다.");
        }
        assertTrue(violations.isEmpty(), () -> "제공되지 않는 내부 API 경로:\n" + violations.stream()
                .map(v -> v.owner() + ": " + v.endpoint().method() + " " + v.endpoint().path()).sorted().reduce("", (a, b) -> a + b + "\n"));
    }

    @Test
    @DisplayName("정규화된 잘못된 경로를 제공 경로와 비교하면 위반으로 잡는다")
    void detectsAnIntentionallyWrongPath() {
        Set<Endpoint> provided = Set.of(new Endpoint("GET", "/internal/v1/auth/members/{}/project-ids"));
        List<Violation> violations = missing(Set.of(new Endpoint("GET", "/internal/v1/auth/members/{}/projects")), provided, "test-client");
        assertTrue(violations.stream().anyMatch(v -> v.endpoint().path().endsWith("/projects")));
    }

    static List<Violation> missing(Set<Endpoint> called, Set<Endpoint> provided, String owner) {
        return called.stream().filter(endpoint -> !provided.contains(endpoint))
                .map(endpoint -> new Violation(owner, endpoint)).toList();
    }

    private List<Violation> findMissingEndpoints(Path root, Set<Endpoint> provided) throws IOException {
        List<Violation> result = new ArrayList<>();
        for (Path file : javaFiles(root).toList()) {
            String text = Files.readString(file);
            List<Endpoint> endpoints = extractCalledEndpoints(file, text);
            result.addAll(missing(new HashSet<>(endpoints), provided, ownerModule(file) + " " + file.getFileName()));
        }
        return result;
    }

    private List<Endpoint> discoverCalledEndpoints(Path root) throws IOException {
        return javaFiles(root).flatMap(file -> {
            try { return extractCalledEndpoints(file, Files.readString(file)).stream(); }
            catch (IOException e) { throw new RuntimeException(e); }
        }).distinct().toList();
    }

    private Map<String, Long> moduleCounts(Path root) throws IOException {
        return javaFiles(root).collect(java.util.stream.Collectors.groupingBy(
                InternalApiPathContractTest::ownerModule,
                java.util.stream.Collectors.flatMapping(file -> {
                    try { return extractCalledEndpoints(file, Files.readString(file)).stream(); }
                    catch (IOException e) { throw new RuntimeException(e); }
                }, java.util.stream.Collectors.counting())));
    }

    private List<Endpoint> extractCalledEndpoints(Path file, String text) {
        List<Endpoint> result = new ArrayList<>();
        Matcher client = CLIENT.matcher(text);
        while (client.find()) {
            String path = client.group(2);
            if (path.startsWith("/internal/")) result.add(new Endpoint(httpMethod(client.group(1)), normalize(path)));
        }
        if (!text.contains("HttpAiAnalysisDispatcher")) {
            Matcher direct = DIRECT_PATH.matcher(text);
            while (direct.find()) result.add(new Endpoint("GET", normalize(direct.group(1))));
        }
        return result;
    }

    private Set<Endpoint> discoverProvidedEndpoints() {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        Set<Endpoint> result = new HashSet<>();
        scanner.findCandidateComponents("com.weave").forEach(bean -> {
            try {
                Class<?> type = Class.forName(bean.getBeanClassName());
                String classPath = mappingPath(AnnotationUtils.findAnnotation(type, RequestMapping.class));
                for (Method method : type.getDeclaredMethods()) {
                    for (String[] mapping : methodMappings(method)) {
                        for (String path : mapping) result.addAll(endpoints(method, classPath, path));
                    }
                }
            } catch (ClassNotFoundException ignored) { }
        });
        return result;
    }

    private static Set<Endpoint> endpoints(Method method, String classPath, String path) {
        Set<Endpoint> result = new HashSet<>();
        String full = normalize(join(classPath, path));
        if (!full.startsWith("/internal/")) return result;
        String[] methods = mappingMethods(method);
        for (String http : methods) result.add(new Endpoint(http, full));
        return result;
    }

    private static List<String[]> methodMappings(Method method) {
        List<String[]> result = new ArrayList<>();
        RequestMapping request = method.getAnnotation(RequestMapping.class);
        if (request != null) result.add(request.path().length == 0 ? request.value() : request.path());
        add(result, method.getAnnotation(GetMapping.class));
        add(result, method.getAnnotation(PostMapping.class));
        add(result, method.getAnnotation(PutMapping.class));
        add(result, method.getAnnotation(PatchMapping.class));
        add(result, method.getAnnotation(DeleteMapping.class));
        return result;
    }

    private static void add(List<String[]> result, Annotation annotation) {
        if (annotation == null) return;
        String[] path = (String[]) AnnotationUtils.getValue(annotation, "path");
        if (path == null || path.length == 0) path = (String[]) AnnotationUtils.getValue(annotation, "value");
        result.add(path == null || path.length == 0 ? new String[]{""} : path);
    }

    private static String[] mappingMethods(Method method) {
        if (method.isAnnotationPresent(GetMapping.class)) return new String[]{"GET"};
        if (method.isAnnotationPresent(PostMapping.class)) return new String[]{"POST"};
        if (method.isAnnotationPresent(PutMapping.class)) return new String[]{"PUT"};
        if (method.isAnnotationPresent(PatchMapping.class)) return new String[]{"PATCH"};
        if (method.isAnnotationPresent(DeleteMapping.class)) return new String[]{"DELETE"};
        RequestMapping mapping = method.getAnnotation(RequestMapping.class);
        if (mapping == null || mapping.method().length == 0) return INTERNAL_METHODS.toArray(String[]::new);
        return java.util.Arrays.stream(mapping.method()).map(m -> m.name()).toArray(String[]::new);
    }

    private static String mappingPath(RequestMapping mapping) {
        if (mapping == null) return "";
        return mapping.path().length == 0 ? first(mapping.value()) : first(mapping.path());
    }

    private static String first(String[] paths) { return paths.length == 0 ? "" : paths[0]; }
    private static String join(String left, String right) { return (left + "/" + right).replaceAll("/{2,}", "/"); }
    static String normalize(String path) { String normalized = path.split("\\?", 2)[0].replaceAll("\\{[^}/]+}", "{}").replaceAll("/{2,}", "/"); return normalized.length() > 1 ? normalized.replaceAll("/$", "") : normalized; }
    private static String httpMethod(String method) { return method.startsWith("get") ? "GET" : "POST"; }
    private static Path repositoryRoot() { return Path.of(System.getProperty("repository.root", "..")); }
    private static String ownerModule(Path file) {
        Path current = file;
        while (current != null && current.getFileName() != null && !"src".equals(current.getFileName().toString())) current = current.getParent();
        return current == null || current.getParent() == null ? "unknown-module" : current.getParent().getFileName().toString();
    }
    private static Stream<Path> javaFiles(Path root) throws IOException { return Files.walk(root).filter(p -> p.toString().contains("/src/main/java/") && p.toString().endsWith(".java")); }
}
