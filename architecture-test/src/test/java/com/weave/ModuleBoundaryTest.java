package com.weave;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 모듈 경계 검사: 다른 파트의 코드는 facade / dto 패키지(하위 포함, 예: common.ai.facade)만 import 할 수 있다.
 * (entity·repository·service·controller 직접 참조 금지) — DB 없이 돌아감.
 */
class ModuleBoundaryTest {

    private static final Set<String> MODULES = Set.of("project", "changerequest", "scope", "estimate", "agreement", "billing", "common", "run", "mail", "chat");
    private static final Set<String> PUBLIC_PACKAGES = Set.of("facade", "dto");
    private static final Pattern IMPORT =
            Pattern.compile("^import\\s+(?:static\\s+)?com\\.weave\\.(\\w+)\\.([\\w.]+)", Pattern.MULTILINE);

    @Test
    void 다른_파트는_facade와_dto만_참조한다() throws IOException {
        List<String> violations = new ArrayList<>();
        Path repository = Path.of(System.getProperty("repository.root", ".."));
        for (Path root : List.of("shared-lib", "identity-service", "project-service", "billing-service", "change-service")
                .stream().map(repository::resolve).map(p -> p.resolve("src/main/java/com/weave")).toList()) {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    String owner = root.relativize(file).getName(0).toString();
                    if (!MODULES.contains(owner)) continue;
                    Matcher m = IMPORT.matcher(Files.readString(file));
                    while (m.find()) {
                        String target = m.group(1);
                        String path = m.group(2);
                        // common.ai.facade 처럼 하위 패키지 안의 facade/dto도 공개 패키지로 본다
                        boolean isPublic = Arrays.stream(path.split("\\.")).anyMatch(PUBLIC_PACKAGES::contains);
                        if (MODULES.contains(target) && !target.equals(owner) && !isPublic) {
                            violations.add(root.relativize(file) + " -> " + target + "." + path);
                        }
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "모듈 경계 위반:\n" + String.join("\n", violations));
    }
}
