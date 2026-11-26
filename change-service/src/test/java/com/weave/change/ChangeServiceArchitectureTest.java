package com.weave.change;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ChangeServiceArchitectureTest {
    @Test
    void moduleHasNoIdentityProjectBillingOrRootAssemblyDependencies() {
        var classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.weave.change", "com.weave.changerequest", "com.weave.scope",
                        "com.weave.estimate", "com.weave.agreement", "com.weave.run", "com.weave.common.ai");
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
                "com.weave.project..", "com.weave.billing..", "com.weave.mail..", "com.weave.integration..",
                "com.weave.global.storage..", "com.weave.common.dto..", "com.weave.common.facade..",
                "com.weave.common.entity..", "com.weave.common.repository..", "com.weave.common.service..",
                "com.weave.common.security..", "com.weave.common.controller..", "com.weave.common.exception..")
                .check(classes);
        noClasses().that().resideInAPackage("..integration..")
                .should().dependOnClassesThat().resideInAnyPackage("..entity..", "..repository..", "..service..")
                .check(classes);
        noClasses().that().resideInAPackage("..controller..")
                .should().dependOnClassesThat().resideInAPackage("..repository..")
                .check(classes);
    }
}
