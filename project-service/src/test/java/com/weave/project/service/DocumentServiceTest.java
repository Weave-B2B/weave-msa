package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.BaselineApplyRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.DocumentCreateRequest;
import com.weave.project.dto.DocumentCreateResponse;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
    private final DocumentService service = new DocumentService(documentRepository, documentVersionRepository,
            mock(BaselineDocumentRepository.class), fileObjectService, baselineService,
            ingestRequester, accessChecker);
    private final CurrentMember pm = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            CompanyRole.PM);
    private Project project;
    private final UUID fileId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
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
    void 기준선_옵션을_주면_새_기준선을_만든다() {
        when(documentRepository.findCodesStartingWith(project, "APV-%")).thenReturn(List.of());
        UUID newBaselineId = UUID.randomUUID();
        when(baselineService.createWithNewVersion(eq(project), any(DocumentVersion.class), eq(JudgmentRole.REFERENCE),
                any(), any(), eq(pm.companyMemberId())))
                .thenReturn(new BaselineCreateResponse(newBaselineId, 2, null, 0, List.of()));

        DocumentCreateResponse response = service.create(project.getProjectId(), pm,
                new DocumentCreateRequest("고객 검수 회신", DocumentType.APPROVAL_EVIDENCE, fileId,
                        DocumentApprovalStatus.APPROVED, null, new BaselineApplyRequest(JudgmentRole.REFERENCE, null, null)));

        assertEquals("APV-001", response.documentCode());
        assertEquals(newBaselineId, response.createdBaselineId());
        verify(baselineService).createWithNewVersion(eq(project), any(DocumentVersion.class), eq(JudgmentRole.REFERENCE),
                any(), any(), eq(pm.companyMemberId()));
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

}
