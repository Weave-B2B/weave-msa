package com.weave.global;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.Repository;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 공통 모듈(shared-lib) 구조 규칙 (ArchUnit). 모든 서비스가 shared-lib를 의존하므로,
 * 업무 코드가 여기 들어와도 컴파일로는 막히지 않는다. 그래서 테스트로 막는다 — DB 없이 돌아감.
 */
class SharedLibArchitectureTest {

    // shared-lib 자기 클래스만 읽는다 (테스트 클래스 제외)
    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(location -> location.contains("/shared-lib/"))
            .importPackages("com.weave");

    @Test
    @DisplayName("공통 모듈의 클래스는 com.weave.global 패키지 안에만 있다")
    void classesResideOnlyInGlobalPackage() {
        classes().should().resideInAPackage("com.weave.global..")
                .because("업무 코드(예: com.weave.agreement.dto)는 공통 모듈에 넣지 않는다. 업무 DTO는 계약만 공유하고 각 서비스가 자기 DTO를 만든다")
                .check(CLASSES);
    }

    @Test
    @DisplayName("공통 모듈에는 엔티티와 레포지토리가 없다")
    void noEntitiesOrRepositories() {
        noClasses().should().beAnnotatedWith(Entity.class)
                .orShould().beAnnotatedWith(Table.class)
                .orShould().beAssignableTo(Repository.class)
                .because("테이블은 각 서비스가 자기 스키마에 갖는다. 공통 모듈이 특정 서비스의 테이블을 가지면 서비스를 따로 배포할 수 없다")
                .check(CLASSES);
    }
}
