package com.weave;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "com.weave")
class IdentityArchitectureTest {
    @ArchTest
    static final ArchRule controllersMustNotAccessRepositories = noClasses()
            .that().resideInAnyPackage("..controller..")
            .should().dependOnClassesThat().resideInAnyPackage("..repository..");

    @ArchTest
    static final ArchRule externalIntegrationsStayInIntegrationPackage = noClasses()
            .that().resideInAnyPackage("com.weave.common..")
            .and().resideOutsideOfPackage("..integration..")
            .should().dependOnClassesThat().haveSimpleNameEndingWith("Client");
}
