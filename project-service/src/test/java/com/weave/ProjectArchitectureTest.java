package com.weave;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

class ProjectArchitectureTest {
    private final JavaClasses classes = new ClassFileImporter().importPackages("com.weave.project");

    @Test
    void controllersMustNotAccessRepositories() {
        noClasses().that().resideInAPackage("com.weave.project.controller..")
                .should().dependOnClassesThat().resideInAPackage("com.weave.project.repository..")
                .check(classes);
    }

    @Test
    void externalIntegrationsStayInIntegrationPackage() {
        noClasses().that().resideInAnyPackage("com.weave.project..")
                .and().resideOutsideOfPackage("com.weave.project.integration..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.weave.common..", "com.weave.changerequest..", "com.weave.billing..",
                        "com.weave.run..", "com.weave.scope..", "com.weave.estimate..",
                        "com.weave.agreement..", "com.weave.mail..")
                .check(classes);
    }
}
