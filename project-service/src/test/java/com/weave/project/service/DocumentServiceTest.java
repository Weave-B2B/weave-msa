package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.BaselineApplyRequest;
import com.weave.project.dto.DocumentCreateRequest;
import com.weave.project.dto.DocumentCreateResponse;
import com.weave.project.dto.DocumentVersionCreateRequest;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentServiceTest {

    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentVersionRepository documentVersionRepository = mock(DocumentVersionRepository.class);
    private final FileObjectService fileObjectService = mock(FileObjectService.class);
    private final BaselineService baselineService = mock(BaselineService.class);
    private final ProjectAccessChecker accessChecker = mock(ProjectAccessChecker.class);
    private final DocumentIngestRequester ingestRequester = mock(DocumentIngestRequester.class);
    private final ProjectIdentityGateway identityGateway = mock(ProjectIdentityGateway.class);
    private final ObjectProvider<ProjectIdentityGateway> identityGatewayProvider = mock(ObjectProvider.class);
    private final BaselineDocumentRepository baselineDocumentRepository = mock(BaselineDocumentRepository.class);
    private final com.weave.project.repository.DocumentChunkRepository chunkRepository = mock(com.weave.project.repository.DocumentChunkRepository.class);
    private final com.weave.project.repository.FileObjectRepository fileObjectRepository = mock(com.weave.project.repository.FileObjectRepository.class);
    private final com.weave.global.storage.ObjectStorage objectStorage = mock(com.weave.global.storage.ObjectStorage.class);
    private final DocumentService service = new DocumentService(documentRepository, documentVersionRepository,
            baselineDocumentRepository, chunkRepository, fileObjectRepository, objectStorage, fileObjectService, baselineService,
            ingestRequester, accessChecker, identityGatewayProvider);
    private final CurrentMember pm = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            CompanyRole.PM);
    private Project project;
    private final UUID fileId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(identityGatewayProvider.getObject()).thenReturn(identityGateway);
        project = Project.create(pm.companyId(), "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null,
                "KRW", pm.companyMemberId());
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        when(accessChecker.getProjectAsPmForUpdate(project.getProjectId(), pm)).thenReturn(project);
        when(fileObjectService.getContractDocumentFile(project, fileId)).thenReturn(mock(FileObject.class));
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> {
            Document saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "documentId", UUID.randomUUID());
            return saved;
        });
        when(documentVersionRepository.save(any(DocumentVersion.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 문서_코드는_유형별_다음_번호로_발급하고_승인_상태를_비우면_초안이다() {
        when(documentRepository.findCodesStartingWith(project, "CTR-%")).thenReturn(List.of("CTR-001", "CTR-009"));

        DocumentCreateResponse response = service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("정보시스템 구축 계약서", DocumentType.CONTRACT, fileId, null, null, null));

        assertEquals("CTR-010", response.documentCode());
        assertEquals(1, response.documentVersionNo());
        assertEquals(null, response.createdBaselineId());
    }

    @Test
    void 세부_유형과_메모를_저장하고_비우면_대표_세부_유형이다() {
        when(documentRepository.findCodesStartingWith(any(Project.class), any())).thenReturn(List.of());
        org.mockito.ArgumentCaptor<com.weave.project.entity.Document> doc = org.mockito.ArgumentCaptor.forClass(com.weave.project.entity.Document.class);
        org.mockito.ArgumentCaptor<DocumentVersion> ver = org.mockito.ArgumentCaptor.forClass(DocumentVersion.class);

        service.create(project.getProjectId(), pm, new DocumentCreateRequest("화면 설계서", DocumentType.FUNCTIONAL_SPEC, fileId,
                null, null, null, com.weave.project.entity.enums.DocumentSubtype.SCREEN_DESIGN, " 1차 화면 "));
        service.create(project.getProjectId(), pm, new DocumentCreateRequest("회의록", DocumentType.OTHER, fileId, null, null, null));

        verify(documentRepository, org.mockito.Mockito.times(2)).save(doc.capture());
        verify(documentVersionRepository, org.mockito.Mockito.times(2)).save(ver.capture());
        assertEquals(com.weave.project.entity.enums.DocumentSubtype.SCREEN_DESIGN, doc.getAllValues().get(0).getDocumentSubtype());
        assertEquals("1차 화면", ver.getAllValues().get(0).getVersionNote());
        assertEquals(com.weave.project.entity.enums.DocumentSubtype.REFERENCE, doc.getAllValues().get(1).getDocumentSubtype());
    }

    @Test
    @DisplayName("MSA 추가: 새 버전 등록 시 versionNote를 저장한다")
    void savesVersionNoteWhenAddingVersion() {
        Document document = Document.create(project, "계약서", DocumentType.CONTRACT, "CTR-001", pm.companyMemberId());
        ReflectionTestUtils.setField(document, "documentId", UUID.randomUUID());
        when(documentRepository.findByDocumentIdAndProject(document.getDocumentId(), project))
                .thenReturn(java.util.Optional.of(document));
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNull(document.getDocumentId(), project))
                .thenReturn(java.util.Optional.of(document));
        when(documentVersionRepository.findMaxVersionNo(document)).thenReturn(1);
        DocumentVersionCreateRequest request = new DocumentVersionCreateRequest(fileId, null, null, "  변경 메모  ", null);

        service.addVersion(project.getProjectId(), document.getDocumentId(), pm, request);

        org.mockito.ArgumentCaptor<DocumentVersion> version = org.mockito.ArgumentCaptor.forClass(DocumentVersion.class);
        verify(documentVersionRepository).save(version.capture());
        assertEquals("변경 메모", version.getValue().getVersionNote());
    }

    @Test
    void 세부_유형과_문서_유형이_맞지_않으면_거절한다() {
        com.weave.global.exception.BusinessException error = org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class, () -> service.create(project.getProjectId(), pm,
                        new DocumentCreateRequest("회의록", DocumentType.CONTRACT, fileId, null, null, null,
                                com.weave.project.entity.enums.DocumentSubtype.MEETING_MINUTES, null)));
        assertEquals(com.weave.project.exception.ProjectErrorCode.DOCUMENT_SUBTYPE_MISMATCH, error.getErrorCode());
    }

    @Test
    void 문서_등록과_새_버전_등록에서_즉시_기준선_편입을_거절한다() {
        var apply = new BaselineApplyRequest(JudgmentRole.REFERENCE, null, null);
        var document = Document.create(project, "계약서", DocumentType.CONTRACT, "CTR-001", pm.companyMemberId());
        UUID documentId = UUID.randomUUID();
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNull(documentId, project))
                .thenReturn(java.util.Optional.of(document));

        var createError = org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.create(project.getProjectId(), pm, new DocumentCreateRequest("계약서",
                        DocumentType.CONTRACT, fileId, DocumentApprovalStatus.APPROVED, null, apply)));
        var versionError = org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.addVersion(project.getProjectId(), documentId, pm,
                        new com.weave.project.dto.DocumentVersionCreateRequest(fileId, DocumentApprovalStatus.APPROVED, null, null, apply)));

        assertEquals(com.weave.project.exception.ProjectErrorCode.BASELINE_DOCUMENT_NOT_READY, createError.getErrorCode());
        assertEquals(createError.getErrorCode(), versionError.getErrorCode());
        org.mockito.Mockito.verifyNoInteractions(ingestRequester, baselineService, documentVersionRepository);
    }
    @Test
    void 일정엑셀은_원본저장_상태이며_색인요청과_기준선_생성을_하지_않는다() {
        when(fileObjectService.getImpactWorkbookFile(project, fileId)).thenReturn(mock(FileObject.class));
        var response = service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("일정 자료", DocumentType.IMPACT_WORKBOOK, fileId,
                        DocumentApprovalStatus.APPROVED, null, null));
        assertEquals(com.weave.project.entity.enums.ProcessingStatus.STORED, response.processingStatus());
        org.mockito.Mockito.verifyNoInteractions(ingestRequester, baselineService);
        verify(fileObjectService).getImpactWorkbookFile(project, fileId);
        org.mockito.Mockito.verify(fileObjectService, org.mockito.Mockito.never()).getContractDocumentFile(project, fileId);
    }

    @Test
    void 일정엑셀은_문서등록시_기준선_반영옵션을_거절한다() {
        when(fileObjectService.getImpactWorkbookFile(project, fileId)).thenReturn(mock(FileObject.class));
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
            () -> service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("일정 자료", DocumentType.IMPACT_WORKBOOK, fileId,
                    DocumentApprovalStatus.APPROVED, null, new BaselineApplyRequest(JudgmentRole.REFERENCE, null, null))));
        org.mockito.Mockito.verifyNoInteractions(ingestRequester, baselineService);
    }

    @Test
    void 문서를_삭제하면_삭제_시각과_삭제자가_남는다() {
        Document document = Document.create(project, "요구사항 정의서", DocumentType.FUNCTIONAL_SPEC, "SPC-001", pm.companyMemberId());
        UUID documentId = UUID.randomUUID();
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNull(documentId, project))
                .thenReturn(java.util.Optional.of(document));
        when(baselineService.findCurrentBaselineDocumentIds(project)).thenReturn(java.util.Set.of());

        service.delete(project.getProjectId(), documentId, pm);

        org.junit.jupiter.api.Assertions.assertTrue(document.isDeleted());
        assertEquals(pm.companyMemberId(), document.getDeletedBy());
    }

    @Test
    void 현재_기준선에_포함된_문서는_삭제할_수_없다() {
        Document document = Document.create(project, "계약서", DocumentType.CONTRACT, "CTR-001", pm.companyMemberId());
        UUID documentId = UUID.randomUUID();
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNull(documentId, project))
                .thenReturn(java.util.Optional.of(document));
        when(baselineService.findCurrentBaselineDocumentIds(project)).thenReturn(java.util.Set.of(documentId));

        com.weave.global.exception.BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class,
                () -> service.delete(project.getProjectId(), documentId, pm));

        assertEquals(com.weave.project.exception.ProjectErrorCode.DOCUMENT_IN_CURRENT_BASELINE, e.getErrorCode());
        org.junit.jupiter.api.Assertions.assertFalse(document.isDeleted());
    }

    private Document trashed(UUID documentId) {
        Document document = Document.create(project, "옛 명세서", DocumentType.FUNCTIONAL_SPEC, "FSP-009", pm.companyMemberId());
        document.delete(pm.companyMemberId());
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNotNull(documentId, project)).thenReturn(java.util.Optional.of(document));
        return document;
    }

    @Test
    void 휴지통_문서를_복원하면_삭제_표시가_사라진다() {
        UUID documentId = UUID.randomUUID();
        Document document = trashed(documentId);

        service.restore(project.getProjectId(), documentId, pm);

        org.junit.jupiter.api.Assertions.assertFalse(document.isDeleted());
        assertEquals(null, document.getDeletedBy());
    }

    @Test
    void 과거_기준선에_쓰인_문서는_완전_삭제할_수_없다() {
        UUID documentId = UUID.randomUUID();
        Document document = trashed(documentId);
        DocumentVersion v = mock(DocumentVersion.class);
        when(documentVersionRepository.findAllByDocument(document)).thenReturn(java.util.List.of(v));
        when(baselineDocumentRepository.existsByDocumentVersionIn(java.util.List.of(v))).thenReturn(true);

        com.weave.global.exception.BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class, () -> service.purge(project.getProjectId(), documentId, pm));

        assertEquals(com.weave.project.exception.ProjectErrorCode.DOCUMENT_USED_IN_BASELINE_HISTORY, e.getErrorCode());
        org.mockito.Mockito.verify(documentRepository, org.mockito.Mockito.never()).delete(any());
        org.mockito.Mockito.verifyNoInteractions(objectStorage);
    }

    @Test
    void 완전_삭제하면_버전_청크_파일과_저장소_파일을_지운다() {
        UUID documentId = UUID.randomUUID();
        Document document = trashed(documentId);
        FileObject file = mock(FileObject.class);
        when(file.getObjectKey()).thenReturn("k/a.pdf");
        DocumentVersion v = mock(DocumentVersion.class);
        when(v.getFileObject()).thenReturn(file);
        when(documentVersionRepository.findAllByDocument(document)).thenReturn(java.util.List.of(v));
        when(documentVersionRepository.countByFileObject(file)).thenReturn(0L);

        service.purge(project.getProjectId(), documentId, pm);

        verify(chunkRepository).deleteByVersions(java.util.List.of(v));
        verify(documentVersionRepository).deleteAll(java.util.List.of(v));
        verify(fileObjectRepository).delete(file);
        verify(documentRepository).delete(document);
        verify(objectStorage).deleteObject("k/a.pdf");
    }

    @Test
    void 휴지통에_없는_문서는_복원하거나_완전_삭제할_수_없다() {
        UUID documentId = UUID.randomUUID();
        when(documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNotNull(documentId, project)).thenReturn(java.util.Optional.empty());
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.purge(project.getProjectId(), documentId, pm));
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.restore(project.getProjectId(), documentId, pm));
    }

    @Test
    void 같은_파일을_다시_올리면_어느_문서에_있는지_알려_주고_거절한다() {
        FileObject file = mock(FileObject.class);
        when(file.getSha256()).thenReturn("a".repeat(64));
        when(file.getFileObjectId()).thenReturn(UUID.randomUUID());
        when(fileObjectService.getContractDocumentFile(project, fileId)).thenReturn(file);
        Document existing = Document.create(project, "FSP-VD-001-v1.0", DocumentType.FUNCTIONAL_SPEC, "FSP-001", pm.companyMemberId());
        FileObject other = mock(FileObject.class);
        when(other.getFileObjectId()).thenReturn(UUID.randomUUID());
        DocumentVersion v = DocumentVersion.create(existing, other, 1, com.weave.project.entity.enums.DocumentApprovalStatus.DRAFT, null, null, pm.companyMemberId());
        when(documentVersionRepository.findSameFileInProject(project, "a".repeat(64))).thenReturn(java.util.List.of(v));

        com.weave.global.exception.BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class,
                () -> service.create(project.getProjectId(), pm, new DocumentCreateRequest("새 이름", DocumentType.FUNCTIONAL_SPEC, fileId, null, null, null)));

        assertEquals(com.weave.project.exception.ProjectErrorCode.DOCUMENT_DUPLICATE_FILE, e.getErrorCode());
        org.junit.jupiter.api.Assertions.assertTrue(e.getMessage().contains("FSP-001"));
        org.mockito.Mockito.verify(documentRepository, org.mockito.Mockito.never()).save(any(Document.class));
    }

    @Test
    void 추출_실패한_문서와_같은_파일을_재등록할_때는_거절하지_않는다() {
        FileObject file = mock(FileObject.class);
        when(file.getSha256()).thenReturn("b".repeat(64));
        when(file.getFileObjectId()).thenReturn(UUID.randomUUID());
        when(file.getOriginalFilename()).thenReturn("FSP-TB-001-v2.0.pdf");
        when(fileObjectService.getContractDocumentFile(project, fileId)).thenReturn(file);

        Document failedDoc = Document.create(project, "FSP-TB-001-v2.0", DocumentType.FUNCTIONAL_SPEC, "FSP-001", pm.companyMemberId());
        FileObject other = mock(FileObject.class);
        when(other.getFileObjectId()).thenReturn(UUID.randomUUID());
        DocumentVersion failedVer = DocumentVersion.create(failedDoc, other, 1,
                com.weave.project.entity.enums.DocumentApprovalStatus.APPROVED, null, null, pm.companyMemberId());
        failedVer.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EMBED, "EMBED_FAILED", "임베딩 실패", true, null);
        when(documentVersionRepository.findSameFileInProject(project, "b".repeat(64))).thenReturn(java.util.List.of(failedVer));
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));
        when(documentVersionRepository.save(any(DocumentVersion.class))).thenAnswer(inv -> inv.getArgument(0));

        DocumentCreateResponse res = service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("FSP-TB-001-v2.0", DocumentType.FUNCTIONAL_SPEC, fileId,
                        com.weave.project.entity.enums.DocumentApprovalStatus.APPROVED, null, null));

        org.junit.jupiter.api.Assertions.assertNotNull(res);
        org.mockito.Mockito.verify(documentRepository).save(any(Document.class));
    }

    @Test
    void 동일_파일이라도_문서유형_승인상태_효력일이_다르면_별도_등록을_허용한다() {
        FileObject file = mock(FileObject.class);
        when(file.getSha256()).thenReturn("c".repeat(64));
        when(file.getFileObjectId()).thenReturn(UUID.randomUUID());
        when(file.getOriginalFilename()).thenReturn("FSP-TB-001-v2.0.pdf");
        when(fileObjectService.getContractDocumentFile(project, fileId)).thenReturn(file);

        Document existing = Document.create(project, "FSP-TB-001-v2.0", DocumentType.FUNCTIONAL_SPEC, "FSP-002", pm.companyMemberId());
        FileObject other = mock(FileObject.class);
        when(other.getFileObjectId()).thenReturn(UUID.randomUUID());
        DocumentVersion readyVer = DocumentVersion.create(existing, other, 1,
                com.weave.project.entity.enums.DocumentApprovalStatus.DRAFT, java.time.LocalDate.of(2026, 7, 13), null, pm.companyMemberId());
        when(documentVersionRepository.findSameFileInProject(project, "c".repeat(64))).thenReturn(java.util.List.of(readyVer));
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));
        when(documentVersionRepository.save(any(DocumentVersion.class))).thenAnswer(inv -> inv.getArgument(0));

        DocumentCreateResponse res = service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("FSP-TB-001-v2.0", DocumentType.FUNCTIONAL_SPEC, fileId,
                        com.weave.project.entity.enums.DocumentApprovalStatus.APPROVED, java.time.LocalDate.of(2026, 8, 1), null));

        org.junit.jupiter.api.Assertions.assertNotNull(res);
        org.mockito.Mockito.verify(documentRepository).save(any(Document.class));
    }
}
