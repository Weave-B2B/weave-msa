package com.weave.project.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.dto.AgreementBaselineCommand;
import com.weave.project.dto.BaselineCreationResult;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.service.BaselineService;
import com.weave.project.service.EffectiveRateCardSnapshotService;
import com.weave.project.service.ProjectAccessChecker;
import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.projectservice.ProjectServiceApplication;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DataJpaTest
@ContextConfiguration(classes = ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({ProjectFacade.class, BaselineService.class, ProjectAccessChecker.class})
class BaselineAgreementIdempotencyPersistenceTest {
    @Autowired BaselineRepository baselines;
    @Autowired BaselineDocumentRepository baselineDocuments;
    @Autowired org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager em;
    @Autowired ProjectFacade facade;
    @MockitoBean ProjectChangeRequestGateway changeRequestGateway;
    @MockitoBean ProjectIdentityGateway identityGateway;
    // ProjectFacade가 의존하지만 이 테스트(기준선 저장)는 실효 단가표를 쓰지 않는다
    @MockitoBean EffectiveRateCardSnapshotService snapshots;

    @Test
    @DisplayName("같은 합의 ID는 실제 DB에서 기준선 하나로 조회된다")
    void storesOneBaselineForOneAgreement() {
        UUID company = UUID.randomUUID(), member = UUID.randomUUID();
        Project project = em.persistAndFlush(Project.create(company, "고객", "프로젝트", ContractType.FIXED_PRICE,
                null, null, "KRW", member));
        Document document = em.persistAndFlush(Document.create(project, "합의서", DocumentType.CONTRACT, "CTR-001", member));
        FileObject file = em.persistAndFlush(FileObject.createPending(company, project, "agreement/" + UUID.randomUUID(),
                "agreement.pdf", "application/pdf", 1, "a".repeat(64), FilePurpose.CONTRACT_DOCUMENT, member));
        DocumentVersion version = em.persistAndFlush(DocumentVersion.create(document, file, 1,
                DocumentApprovalStatus.APPROVED, null, member));
        version.markProcessingReady("qa", 1);
        em.flush();
        em.clear();

        UUID agreement = UUID.randomUUID();
        AgreementBaselineCommand command = new AgreementBaselineCommand(project.getProjectId(), null, agreement,
                version.getDocumentVersionId(), java.time.LocalDate.of(2026, 11, 30), "합의", member);
        BaselineCreationResult first = facade.createBaselineFromAgreement(command);
        em.flush();
        em.clear();
        BaselineCreationResult second = facade.createBaselineFromAgreement(command);
        assertThat(second.baselineId()).isEqualTo(first.baselineId());
        assertThat(second.baselineVersionNo()).isEqualTo(first.baselineVersionNo());
        assertThat(baselines.findAll().stream().filter(value -> agreement.equals(value.getChangeAgreementId())).count()).isEqualTo(1);
        assertThat(baselineDocuments.findWithVersionByBaseline(baselines.findByChangeAgreementId(agreement).orElseThrow()))
                .extracting(value -> value.getDocumentVersion().getDocumentVersionId()).containsExactly(version.getDocumentVersionId());
    }
}
