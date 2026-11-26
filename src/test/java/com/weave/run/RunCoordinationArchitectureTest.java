package com.weave.run;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** Run 서비스의 인증·조직 직접 의존과 Gateway의 외부 의존을 막는다. */
class RunCoordinationArchitectureTest {
    @Test
    void coordinationUsesOwnedAuthorizationContract() {
        var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.weave.run");
        noClasses().that().resideInAPackage("com.weave.run..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.weave.common.dto..", "com.weave.common.facade..",
                        "com.weave.common.entity..", "com.weave.common.repository..",
                        "com.weave.common.service..", "com.weave.common.security..",
                        "com.weave.project..", "com.weave.integration..")
                .check(classes);
        noClasses().that().resideInAPackage("com.weave.run.integration..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.weave.common..", "com.weave.project..", "com.weave.integration..")
                .check(classes);
    }
}
