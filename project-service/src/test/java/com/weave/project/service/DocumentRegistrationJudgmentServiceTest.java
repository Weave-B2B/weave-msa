package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.JudgmentResponse;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.Link;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.Status;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.service.DocumentRegistrationAiClient.AiJudgment;
import com.weave.project.service.DocumentRegistrationAiClient.ArchiveDocument;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class DocumentRegistrationJudgmentServiceTest {

    private final ProjectAccessChecker accessChecker = mock(ProjectAccessChecker.class);
    private final FileObjectService fileObjectService = mock(FileObjectService.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentVersionRepository documentVersionRepository = mock(DocumentVersionRepository.class);
    private final DocumentRegistrationAiClient aiClient = mock(DocumentRegistrationAiClient.class);
    private final DocumentRegistrationJudgmentService service = new DocumentRegistrationJudgmentService(
            accessChecker, fileObjectService, documentRepository, documentVersionRepository, aiClient);
    private final CurrentMember pm = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);
    private Project project;
    private Document spec;

    @BeforeEach
    void setUp() {
        project = Project.create(pm.companyId(), "트립브랜치", "트립브랜치 구축", ContractType.FIXED_PRICE, null, null, "KRW",
                pm.companyMemberId());
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        when(accessChecker.getProjectAsPm(project.getProjectId(), pm)).thenReturn(project);
        spec = document("TripBranch 기능명세서", DocumentType.FUNCTIONAL_SPEC, DocumentSubtype.SCREEN_DESIGN, "FSP-001");
        FileObject old = file("FSP-TB-001-v2.0.pdf", FilePurpose.CONTRACT_DOCUMENT);
        DocumentVersion v2 = DocumentVersion.create(spec, old, 2, DocumentApprovalStatus.DRAFT, null, pm.companyMemberId());
        when(documentRepository.findByProjectAndDeletedAtIsNull(project)).thenReturn(List.of(spec));
        when(documentVersionRepository.findLatestByDocuments(anyList())).thenReturn(List.of(v2));
        when(aiClient.enabled()).thenReturn(true);
    }

    @Test
    void newVersionFollowsTargetDocumentTitleAndSubtype() {
        FileObject upload = upload("명세서 최종.pdf", FilePurpose.CONTRACT_DOCUMENT);
        when(aiClient.judge(eq(project.getProjectId()), eq(upload.getObjectKey()), eq("application/pdf"), eq("명세서 최종.pdf"), anyList()))
                .thenReturn(Optional.of(ai("FUNCTIONAL_SPEC", "high", "new_version", spec.getDocumentId().toString(), "high")));

        JudgmentResponse res = service.judge(project.getProjectId(), pm, upload.getFileObjectId());

        assertThat(res.status()).isEqualTo(Status.JUDGED);
        assertThat(res.link()).isEqualTo(Link.NEW_VERSION);
        assertThat(res.linkDocumentId()).isEqualTo(spec.getDocumentId());
        assertThat(res.documentTitle()).isEqualTo("TripBranch 기능명세서");
        assertThat(res.documentSubtype()).isEqualTo(DocumentSubtype.SCREEN_DESIGN);
        assertThat(res.versionLabel()).isEqualTo("3.0");
        assertThat(res.documentEffectiveDate()).isEqualTo(LocalDate.of(2026, 10, 14));
        assertThat(res.needsReview()).isFalse();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ArchiveDocument>> archive = ArgumentCaptor.forClass(List.class);
        verify(aiClient).judge(eq(project.getProjectId()), anyString(), anyString(), anyString(), archive.capture());
        assertThat(archive.getValue()).singleElement().satisfies(a -> {
            assertThat(a.documentId()).isEqualTo(spec.getDocumentId().toString());
            assertThat(a.latestVersionNo()).isEqualTo(2);
            assertThat(a.latestFilename()).isEqualTo("FSP-TB-001-v2.0.pdf");
        });
    }

    @Test
    void unknownTargetBecomesNewDocumentAndNeedsReview() {
        FileObject upload = upload("문서_01.pdf", FilePurpose.CONTRACT_DOCUMENT);
        when(aiClient.judge(eq(project.getProjectId()), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(Optional.of(ai("CHANGE_REQUEST", "high", "new_version", UUID.randomUUID().toString(), "high")));

        JudgmentResponse res = service.judge(project.getProjectId(), pm, upload.getFileObjectId());

        assertThat(res.link()).isEqualTo(Link.NEW);
        assertThat(res.linkDocumentId()).isNull();
        assertThat(res.documentSubtype()).isEqualTo(DocumentSubtype.CHANGE_REQUEST);
        assertThat(res.documentType()).isEqualTo(DocumentType.OTHER);
        assertThat(res.documentTitle()).isEqualTo("변경 문서");
        assertThat(res.needsReview()).isTrue();
    }

    @Test
    void invalidSubtypeFallsBackToUnclassifiedAndNeedsReview() {
        FileObject upload = upload("a.pdf", FilePurpose.CONTRACT_DOCUMENT);
        when(aiClient.judge(eq(project.getProjectId()), anyString(), anyString(), anyString(), anyList()))
                .thenReturn(Optional.of(ai("NOPE", "high", "new", null, "high")));

        JudgmentResponse res = service.judge(project.getProjectId(), pm, upload.getFileObjectId());

        assertThat(res.documentSubtype()).isEqualTo(DocumentSubtype.UNCLASSIFIED);
        assertThat(res.subtypeConfident()).isFalse();
        assertThat(res.needsReview()).isTrue();
    }

    @Test
    void aiFailureReturnsFailedWithFilenameTitle() {
        FileObject upload = upload("최종_수정본(2).pdf", FilePurpose.CONTRACT_DOCUMENT);
        when(aiClient.judge(eq(project.getProjectId()), anyString(), anyString(), anyString(), anyList())).thenThrow(new IllegalStateException("timeout"));

        JudgmentResponse res = service.judge(project.getProjectId(), pm, upload.getFileObjectId());

        assertThat(res.status()).isEqualTo(Status.FAILED);
        assertThat(res.documentTitle()).isEqualTo("최종_수정본(2)");
        assertThat(res.needsReview()).isTrue();
        assertThat(res.message()).contains("직접 확인");
    }

    @Test
    void workbookIsJudgedByNameWithoutAi() {
        Document workbook = document("일정공수_TB", DocumentType.IMPACT_WORKBOOK, DocumentSubtype.IMPACT_WORKBOOK, "IMP-001");
        when(documentRepository.findByProjectAndDeletedAtIsNull(project)).thenReturn(List.of(spec, workbook));
        FileObject upload = upload("일정공수_TB_v2.xlsx", FilePurpose.IMPACT_WORKBOOK);

        JudgmentResponse res = service.judge(project.getProjectId(), pm, upload.getFileObjectId());

        assertThat(res.documentSubtype()).isEqualTo(DocumentSubtype.IMPACT_WORKBOOK);
        assertThat(res.link()).isEqualTo(Link.NEW_VERSION);
        assertThat(res.linkDocumentId()).isEqualTo(workbook.getDocumentId());
        verify(aiClient, never()).judge(eq(project.getProjectId()), anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void stemDropsVersionSuffixes() {
        assertThat(DocumentRegistrationJudgmentService.stem("일정공수_TB_v2.xlsx")).isEqualTo("일정공수_tb");
        assertThat(DocumentRegistrationJudgmentService.stem("SOW-TB-001-v2.0.pdf")).isEqualTo("sow-tb-001");
        assertThat(DocumentRegistrationJudgmentService.stem("명세서(2).pdf")).isEqualTo("명세서");
    }

    private AiJudgment ai(String subtype, String subtypeConfidence, String link, String linkId, String linkConfidence) {
        return new AiJudgment(subtype, subtypeConfidence, "변경 문서", "FSP-TB-001", "3.0", "2026-10-14", false, null,
                link, linkId, linkConfidence, "표지 문서번호가 같다", false, null);
    }

    private Document document(String title, DocumentType type, DocumentSubtype subtype, String code) {
        Document d = Document.create(project, title, type, subtype, code, pm.companyMemberId());
        ReflectionTestUtils.setField(d, "documentId", UUID.randomUUID());
        return d;
    }

    private FileObject file(String name, FilePurpose purpose) {
        String mime = purpose == FilePurpose.IMPACT_WORKBOOK
                ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "application/pdf";
        FileObject f = FileObject.createPending(pm.companyId(), project, "projects/" + UUID.randomUUID(), name, mime, 10,
                "0".repeat(64), purpose, pm.companyMemberId());
        ReflectionTestUtils.setField(f, "fileObjectId", UUID.randomUUID());
        return f;
    }

    private FileObject upload(String name, FilePurpose purpose) {
        FileObject f = file(name, purpose);
        when(fileObjectService.getRegistrableFile(project, f.getFileObjectId())).thenReturn(f);
        return f;
    }
}
