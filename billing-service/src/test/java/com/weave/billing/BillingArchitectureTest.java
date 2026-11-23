package com.weave.billing;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 청구 서비스 구조 규칙 (ArchUnit). 다른 서비스와의 경계는 Gradle 모듈 의존(shared-lib만 허용)이 막고,
 * 여기서는 서비스 안의 규칙만 검사한다 — DB 없이 돌아감.
 */
class BillingArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.weave.billing");

    @Test
    @DisplayName("controller는 repository를 직접 쓰지 않는다")
    void controllersDoNotUseRepositories() {
        noClasses().that().resideInAPackage("..controller..")
                .should().dependOnClassesThat().resideInAPackage("..repository..")
                .because("조회·저장은 service를 거친다")
                .check(CLASSES);
    }

    @Test
    @DisplayName("다른 서비스를 부르는 HTTP 클라이언트는 integration 패키지에서만 쓴다")
    void httpClientsOnlyInIntegration() {
        noClasses().that().resideOutsideOfPackage("com.weave.billing.integration..")
                .should().dependOnClassesThat().resideInAPackage("org.springframework.web.client..")
                .because("다른 서비스 호출을 BillingExternalGateway 구현 한곳에 모아, 계약이 바뀌면 고칠 곳이 하나가 되게 한다")
                .allowEmptyShould(true)
                .check(CLASSES);
    }
}
