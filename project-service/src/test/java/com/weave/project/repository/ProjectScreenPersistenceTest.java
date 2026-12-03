package com.weave.project.repository;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.entity.enums.JudgmentRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A 화면 기준 쿼리(문서 검색·문서 코드·기준선 문서 제외·청크 조회)를 로컬 Postgres에서 확인한다.
 * WEAVE_DB_TEST=true 일 때만 실행. 테스트 데이터는 롤백된다.
 */
@DataJpaTest
@ContextConfiguration(classes = com.weave.projectservice.ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ProjectScreenPersistenceTest {

    @Autowired private EntityManager em;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private DocumentRepository documentRepository;
    @Autowired private DocumentVersionRepository documentVersionRepository;
    @Autowired private BaselineDocumentRepository baselineDocumentRepository;
    @Autowired private BaselineRepository baselineRepository;
    @Autowired private DocumentChunkRepository documentChunkRepository;

    private final UUID companyId = UUID.randomUUID();
    private final UUID memberId = UUID.randomUUID();
    private Project project;
    private Document contract;
    private DocumentVersion contractV1;

    @BeforeEach
    void setUp() {
        project = Project.create(companyId, "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null, "KRW", memberId);
        em.persist(project);
        contract = Document.create(project, "정보시스템_구축 계약서", DocumentType.CONTRACT, "CTR-001", memberId);
        em.persist(contract);
        FileObject file = FileObject.createPending(companyId, project, "k/" + UUID.randomUUID(), "a.pdf",
                "application/pdf", 10, "0".repeat(64), FilePurpose.CONTRACT_DOCUMENT, memberId);
        em.persist(file);
        contractV1 = DocumentVersion.create(contract, file, 1, DocumentApprovalStatus.DRAFT, null, memberId);
        em.persist(contractV1);
        em.flush();
    }

    @Test
    @DisplayName("문서 검색은 제목·코드 부분 일치이고 _는 글자 그대로 찾는다")
    void searchByTitleOrCode() {
        PageRequest page = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        List<DocumentType> types = List.of(DocumentType.CONTRACT, DocumentType.SOW);

        assertThat(documentRepository.search(project, types, "%ctr-0%", page).getContent()).containsExactly(contract);
        assertThat(documentRepository.search(project, types, "%\\_구축%", page).getContent()).containsExactly(contract);
        assertThat(documentRepository.search(project, types, "%x\\_%", page).getContent()).isEmpty();
        assertThat(documentRepository.search(project, List.of(DocumentType.QUOTATION), "%", page).getContent()).isEmpty();
        assertThat(documentRepository.findSameTitle(project, " 정보시스템_구축 계약서 ")).containsExactly(contract);
        assertThat(documentRepository.findCodesStartingWith(project, "CTR-%")).containsExactly("CTR-001");
        assertThat(projectRepository.findByCompanyIdOrderByCreatedAtDesc(companyId)).containsExactly(project);
    }

    @Test
    @DisplayName("기준선 문서의 판단 역할이 저장되고 종료한 기준선은 최근 기준선으로 찾는다")
    void judgmentRoleAndEndedBaseline() {
        Baseline baseline = Baseline.createActive(project, 1, LocalDate.now(), null, memberId);
        em.persist(baseline);
        em.persist(BaselineDocument.create(baseline, contractV1, JudgmentRole.REFERENCE));
        baseline.end(memberId);
        em.flush();
        em.clear();

        Baseline found = em.find(Baseline.class, baseline.getBaselineId());
        assertThat(baselineDocumentRepository.findWithVersionByBaseline(found))
                .extracting(BaselineDocument::getJudgmentRole).containsExactly(JudgmentRole.REFERENCE);
        assertThat(baselineRepository.findFirstByProjectOrderByBaselineVersionNoDesc(em.find(Project.class,
                project.getProjectId()))).get().extracting(Baseline::getBaselineStatus).isEqualTo(BaselineStatus.ENDED);
    }

    @Test
    @DisplayName("수동 근거 청크를 저장하고 페이지·위치 순으로 조회한다")
    void manualChunk() {
        documentChunkRepository.save(DocumentChunk.createManual(contractV1, "제2조 과업 범위", 2, "제2조", 10, 20));
        documentChunkRepository.save(DocumentChunk.createManual(contractV1, "제1조 목적", 1, "제1조", 0, 9));
        em.flush();

        PageRequest page = PageRequest.of(0, 10, Sort.by("pageNumber", "startOffset"));
        assertThat(documentChunkRepository.findByDocumentVersion(contractV1, page).getContent())
                .extracting(DocumentChunk::getParagraphRef).containsExactly("제1조", "제2조");
        assertThat(documentChunkRepository.findByDocumentVersionAndPageNumber(contractV1, 2, page).getContent())
                .extracting(DocumentChunk::getChunkOrigin).containsExactly(DocumentChunk.ORIGIN_MANUAL);
    }
    @Test
    void 일정자료_쿼리는_승인과_적용일을_확인하고_버전을_고정한다() {
        var doc=Document.create(project,"일정",DocumentType.IMPACT_WORKBOOK,"IMP-001",memberId);
        em.persist(doc);
        var file=FileObject.createPending(companyId,project,"k/"+UUID.randomUUID(),"schedule.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",100,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK,memberId);
        file.markUploaded(); em.persist(file);
        var approved=DocumentVersion.create(doc,file,1,DocumentApprovalStatus.APPROVED,LocalDate.of(2026,11,19),memberId); em.persist(approved);
        var draft=DocumentVersion.create(doc,file,2,DocumentApprovalStatus.DRAFT,LocalDate.of(2026,11,19),memberId); em.persist(draft);
        var future=DocumentVersion.create(doc,file,3,DocumentApprovalStatus.APPROVED,LocalDate.of(2026,11,20),memberId); em.persist(future);
        em.flush(); em.clear();
        var found=documentVersionRepository.findImpactWorkbooks(project.getProjectId(),DocumentType.IMPACT_WORKBOOK,
            DocumentApprovalStatus.APPROVED,com.weave.project.entity.enums.ProcessingStatus.STORED,LocalDate.of(2026,11,19),PageRequest.of(0,1));
        assertThat(found).extracting(DocumentVersion::getDocumentVersionId).containsExactly(approved.getDocumentVersionId());
        assertThat(found.getFirst().getExtractionRequestId()).isNull();
        assertThat(documentVersionRepository.findImpactWorkbooks(project.getProjectId(),DocumentType.IMPACT_WORKBOOK,
            DocumentApprovalStatus.APPROVED,com.weave.project.entity.enums.ProcessingStatus.STORED,LocalDate.of(2026,11,18),PageRequest.of(0,1))).isEmpty();
        // 삭제한 문서의 일정자료는 영향 산정에 쓰지 않는다
        em.find(Document.class,doc.getDocumentId()).delete(memberId); em.flush(); em.clear();
        assertThat(documentVersionRepository.findImpactWorkbooks(project.getProjectId(),DocumentType.IMPACT_WORKBOOK,
            DocumentApprovalStatus.APPROVED,com.weave.project.entity.enums.ProcessingStatus.STORED,LocalDate.of(2026,11,19),PageRequest.of(0,1))).isEmpty();
        var facade = new com.weave.project.facade.ProjectFacade(projectRepository,null,documentVersionRepository,
            documentChunkRepository,baselineRepository,baselineDocumentRepository,null,null,null,null,
            org.mockito.Mockito.mock(com.weave.project.repository.ProjectMarginBasisRepository.class));
        // 조회 당시 날짜와 관계없이, 잘못된 버전·해시로는 승인할 수 없다.
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
            ()->facade.assertImpactWorkbookCurrent(project.getProjectId(),UUID.randomUUID(),"wrong"));
    }

}
