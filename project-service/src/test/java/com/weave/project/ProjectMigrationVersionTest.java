package com.weave.project;

import static org.junit.jupiter.api.Assertions.*;
import java.util.TreeMap;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class ProjectMigrationVersionTest {
    @Test void migrationVersionsAreUniqueInPackagedClasspath() throws Exception {
        var resources = new PathMatchingResourcePatternResolver().getResources("classpath*:db/project/V*__*.sql");
        assertTrue(resources.length > 0, "Project Flyway migrations must be packaged");
        var seen = new TreeMap<MigrationVersion, String>();
        for (var resource : resources) {
            String name = resource.getFilename();
            var version = MigrationVersion.fromVersion(name.substring(1, name.indexOf("__")));
            String previous = seen.putIfAbsent(version, name);
            assertNull(previous, "Duplicate migration version: " + previous + " and " + name);
        }
    }
}
