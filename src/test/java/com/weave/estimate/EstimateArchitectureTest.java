package com.weave.estimate;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class EstimateArchitectureTest {
    @Test
    void estimateUsesOwnedExternalContracts() {
        var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.weave.estimate");
        noClasses().that().resideInAPackage("com.weave.estimate..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.weave.project..", "com.weave.integration..",
                        "com.weave.common.dto..", "com.weave.common.facade..",
                        "com.weave.common.entity..", "com.weave.common.repository..",
                        "com.weave.common.service..", "com.weave.common.security..")
                .check(classes);
        noClasses().that().resideInAPackage("com.weave.estimate.integration..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.weave.project..", "com.weave.common..", "com.weave.integration..")
                .check(classes);
    }
}
