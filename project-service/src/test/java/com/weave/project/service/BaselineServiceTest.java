package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.BaselineCreateRequest;
import com.weave.project.dto.BaselineChangeRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineChangedEvent;
import com.weave.project.dto.BaselineDetailResponse;
import com.weave.project.dto.BaselineDocumentInput;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentRoleDisplay;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BaselineServiceTest {

    private final BaselineRepository baselineRepository = mock(BaselineRepository.class);
    private final BaselineDocumentRepository baselineDocumentRepository = mock(BaselineDocumentRepository.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentVersionRepository documentVersionRepository = mock(DocumentVersionRepository.class);
    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final ProjectAccessChecker accessChecker = mock(ProjectAccessChecker.class);
    private final ProjectChangeRequestGateway changeRequestFacade = mock(ProjectChangeRequestGateway.class);
    private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
    private final BaselineService service = new BaselineService(baselineRepository, baselineDocumentRepository,
            documentRepository, documentVersionRepository, projectRepository, accessChecker, changeRequestFacade, eventPublisher);
    private final CurrentMember pm = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            CompanyRole.PM);
    private Project project;

    @BeforeEach
    void setUp() {
        project = Project.create(pm.companyId(), "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null,
                "KRW", pm.companyMemberId());
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        when(projectRepository.findById(project.getProjectId())).thenReturn(Optional.of(project));
        when(accessChecker.getProjectAsPmForUpdate(project.getProjectId(), pm)).thenReturn(project);
        when(accessChecker.getProjectForBaselineChange(org.mockito.ArgumentMatchers.eq(project.getProjectId()), any(CurrentMember.class),
                org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(project);
        when(documentVersionRepository.findLatestVersionNos(project)).thenReturn(List.of());
        when(baselineRepository.save(any(Baseline.class))).thenAnswer(invocation -> {
            Baseline saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "baselineId", UUID.randomUUID());
            return saved;
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void 현재_버전에_적용하면_현재를_고치지_않고_같은_문서를_새_버전으로_바꾼_새_기준선을_만든다() {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE))
                .thenReturn(Optional.of(current));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(1);
        Document spec = document("기능명세서", DocumentType.FUNCTIONAL_SPEC);
        DocumentVersion v1 = version(spec, 1, DocumentApprovalStatus.APPROVED);
        DocumentVersion v2 = version(spec, 2, DocumentApprovalStatus.DRAFT);
        DocumentVersion quote = version(document("견적서", DocumentType.QUOTATION), 1, DocumentApprovalStatus.APPROVED);
        when(baselineDocumentRepository.findWithVersionByBaseline(current)).thenReturn(List.of(
                BaselineDocument.create(current, v1), BaselineDocument.create(current, quote, JudgmentRole.REFERENCE)));
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return java.util.stream.Stream.of(v1, v2, quote).filter(v -> ids.contains(v.getDocumentVersionId())).toList();
        });

        BaselineCreateResponse created = service.addDocuments(project.getProjectId(), current.getBaselineId(), pm,
                List.of(new BaselineDocumentInput(v2.getDocumentVersionId(), null)), null, null);

        assertEquals(2, created.baselineVersionNo());
        assertEquals(current.getBaselineId(), created.previousBaselineId());
        assertEquals(BaselineStatus.SUPERSEDED, current.getBaselineStatus());
        assertEquals(LocalDate.of(2026, 11, 1), savedBaseline().getBaselineEffectiveDate());
        ArgumentCaptor<List<BaselineDocument>> saved = ArgumentCaptor.forClass(List.class);
        verify(baselineDocumentRepository).saveAll(saved.capture());
        assertEquals(List.of(quote, v2), saved.getValue().stream().map(BaselineDocument::getDocumentVersion).toList());
        assertEquals(List.of(JudgmentRole.REFERENCE, JudgmentRole.BASELINE),
                saved.getValue().stream().map(BaselineDocument::getJudgmentRole).toList());
    }

    @Test
    void 마지막_문서는_뺄_수_없다() {
        Baseline current = baseline(1);
        DocumentVersion only = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        when(baselineDocumentRepository.findWithVersionByBaseline(current))
                .thenReturn(List.of(BaselineDocument.create(current, only)));

        BusinessException error = assertThrows(BusinessException.class, () -> service.removeDocument(
                project.getProjectId(), current.getBaselineId(), only.getDocumentVersionId(), pm, null));

        assertEquals(ProjectErrorCode.BASELINE_EMPTY, error.getErrorCode());
    }

    private Baseline savedBaseline() {
        ArgumentCaptor<Baseline> captor = ArgumentCaptor.forClass(Baseline.class);
        verify(baselineRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void 지난_기준선은_편집할_수_없다() {
        Baseline old = baseline(1);
        old.supersede();

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.end(project.getProjectId(), old.getBaselineId(), pm));

        assertEquals(ProjectErrorCode.BASELINE_NOT_CURRENT, error.getErrorCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 종료_후_기준_수정은_다음_번호로_만들고_종료된_기준선을_이전_기준선으로_본다() {
        Baseline ended = baseline(2);
        ended.end(pm.companyMemberId());
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE))
                .thenReturn(Optional.empty());
        when(baselineRepository.findFirstByProjectOrderByBaselineVersionNoDesc(project)).thenReturn(Optional.of(ended));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(2);
        when(changeRequestFacade.countReanalysisTargets(ended.getBaselineId())).thenReturn(3L);
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.DRAFT);
        DocumentVersion quote = version(document("견적서", DocumentType.QUOTATION), 1, DocumentApprovalStatus.APPROVED);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(contract, quote));

        BaselineCreateResponse created = service.create(project.getProjectId(), pm, new BaselineCreateRequest(
                List.of(new BaselineDocumentInput(contract.getDocumentVersionId(), null),
                        new BaselineDocumentInput(quote.getDocumentVersionId(), JudgmentRole.REFERENCE)),
                null, null, null, null));

        assertEquals(3, created.baselineVersionNo());
        assertEquals(ended.getBaselineId(), created.previousBaselineId());
        assertEquals(3, created.reanalysisTargetCount());
        ArgumentCaptor<List<BaselineDocument>> saved = ArgumentCaptor.forClass(List.class);
        verify(baselineDocumentRepository).saveAll(saved.capture());
        assertEquals(List.of(JudgmentRole.BASELINE, JudgmentRole.REFERENCE),
                saved.getValue().stream().map(BaselineDocument::getJudgmentRole).toList());
    }

    @Test
    void 판단_역할_표시는_초안이면_검토_중이다() {
        Baseline current = baseline(1);
        DocumentVersion draft = version(document("SOW", DocumentType.SOW), 1, DocumentApprovalStatus.DRAFT);
        when(baselineDocumentRepository.findWithVersionByBaseline(current))
                .thenReturn(List.of(BaselineDocument.create(current, draft)));
        when(accessChecker.getProjectAsMember(project.getProjectId(), pm)).thenReturn(project);

        BaselineDetailResponse detail = service.get(project.getProjectId(), current.getBaselineId(), pm);

        assertEquals(DocumentRoleDisplay.UNDER_REVIEW, detail.documents().get(0).roleDisplay());
        assertEquals("SOW-001", detail.documents().get(0).documentCode());
    }

    private Baseline baseline(int no) {
        Baseline baseline = Baseline.createActive(project, no, LocalDate.of(2026, 11, 1), null, pm.companyMemberId());
        ReflectionTestUtils.setField(baseline, "baselineId", UUID.randomUUID());
        when(baselineRepository.findByBaselineIdAndProject(baseline.getBaselineId(), project))
                .thenReturn(Optional.of(baseline));
        return baseline;
    }

    private Document document(String title, DocumentType type) {
        Document document = Document.create(project, title, type, type.codePrefix() + "-001", pm.companyMemberId());
        ReflectionTestUtils.setField(document, "documentId", UUID.randomUUID());
        return document;
    }

    private DocumentVersion version(Document document, int no, DocumentApprovalStatus status) {
        DocumentVersion version = DocumentVersion.create(document, mock(FileObject.class), no, status, null,
                pm.companyMemberId());
        ReflectionTestUtils.setField(version, "documentVersionId", UUID.randomUUID());
        if (!document.getDocumentType().isImpactOnly()) {
            version.markProcessingReady("v1", 1);
        }
        return version;
    }
    @Test
    void 확정_요청이면_판단_근거_버전은_승인되고_참고용은_그대로다() {
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.empty());
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.DRAFT);
        DocumentVersion quote = version(document("견적서", DocumentType.QUOTATION), 1, DocumentApprovalStatus.DRAFT);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return java.util.stream.Stream.of(contract, quote).filter(v -> ids.contains(v.getDocumentVersionId())).toList();
        });

        service.create(project.getProjectId(), pm, new BaselineCreateRequest(
                List.of(new BaselineDocumentInput(contract.getDocumentVersionId(), JudgmentRole.BASELINE),
                        new BaselineDocumentInput(quote.getDocumentVersionId(), JudgmentRole.REFERENCE)),
                null, null, null, null, true));

        assertEquals(DocumentApprovalStatus.APPROVED, contract.getDocumentApprovalStatus());
        assertEquals(DocumentApprovalStatus.DRAFT, quote.getDocumentApprovalStatus());
    }

    @Test
    void 확정_요청이_없으면_기존처럼_초안을_그대로_둔다() {
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.empty());
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.DRAFT);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(contract));

        service.create(project.getProjectId(), pm, new BaselineCreateRequest(
                List.of(new BaselineDocumentInput(contract.getDocumentVersionId(), JudgmentRole.BASELINE)), null, null, null, null));

        assertEquals(DocumentApprovalStatus.DRAFT, contract.getDocumentApprovalStatus());
    }

    @Test
    void 확정_요청이면_회의록_참고자료는_판단_근거로_넣을_수_없다() {
        DocumentVersion minutes = version(document("회의록", DocumentType.OTHER), 1, DocumentApprovalStatus.DRAFT);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(minutes));

        BusinessException error = assertThrows(BusinessException.class, () -> service.create(project.getProjectId(), pm,
                new BaselineCreateRequest(List.of(new BaselineDocumentInput(minutes.getDocumentVersionId(), JudgmentRole.BASELINE)),
                        null, null, null, null, true)));

        assertEquals(ProjectErrorCode.BASELINE_ROLE_NOT_ALLOWED, error.getErrorCode());
        assertEquals(DocumentApprovalStatus.DRAFT, minutes.getDocumentApprovalStatus());
        org.mockito.Mockito.verify(baselineRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void 확정_요청으로_판단_근거로_바꾸면_그_버전을_승인한다() {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(1);
        DocumentVersion spec = version(document("기능명세서", DocumentType.FUNCTIONAL_SPEC), 1, DocumentApprovalStatus.DRAFT);
        when(baselineDocumentRepository.findWithVersionByBaseline(current))
                .thenReturn(List.of(BaselineDocument.create(current, spec, JudgmentRole.REFERENCE)));
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(spec));

        service.changeDocumentRole(project.getProjectId(), current.getBaselineId(), spec.getDocumentVersionId(), pm,
                JudgmentRole.BASELINE, null, true);

        assertEquals(DocumentApprovalStatus.APPROVED, spec.getDocumentApprovalStatus());
    }

    @Test
    void 확정_모드에서_참고용만_추가하면_멤버_권한으로_검사하고_승인하지_않는다() {
        DocumentVersion minutes = addOne(DocumentType.OTHER, JudgmentRole.REFERENCE);
        verify(accessChecker).getProjectForBaselineChange(project.getProjectId(), pm, false);
        assertEquals(DocumentApprovalStatus.DRAFT, minutes.getDocumentApprovalStatus());
    }

    @Test
    void 확정_모드에서_판단_근거를_추가하면_관리_권한으로_검사하고_승인한다() {
        DocumentVersion spec = addOne(DocumentType.FUNCTIONAL_SPEC, JudgmentRole.BASELINE);
        verify(accessChecker).getProjectForBaselineChange(project.getProjectId(), pm, true);
        assertEquals(DocumentApprovalStatus.APPROVED, spec.getDocumentApprovalStatus());
    }

    private DocumentVersion addOne(DocumentType type, JudgmentRole role) {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(1);
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        DocumentVersion added = version(document("추가 문서", type), 1, DocumentApprovalStatus.DRAFT);
        when(baselineDocumentRepository.findWithVersionByBaseline(current)).thenReturn(List.of(BaselineDocument.create(current, contract)));
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return java.util.stream.Stream.of(contract, added).filter(v -> ids.contains(v.getDocumentVersionId())).toList();
        });
        service.addDocuments(project.getProjectId(), current.getBaselineId(), pm,
                List.of(new BaselineDocumentInput(added.getDocumentVersionId(), role)), null, null, true);
        return added;
    }

    @Test
    void 일정엑셀은_참고문서_역할로도_계약기준선에_넣을_수_없다() {
        var v = version(document("일정", DocumentType.IMPACT_WORKBOOK), 1, DocumentApprovalStatus.APPROVED);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(v));
        var request = new BaselineCreateRequest(List.of(new BaselineDocumentInput(v.getDocumentVersionId(), JudgmentRole.REFERENCE)), null, null, null, null);
        assertThrows(BusinessException.class, () -> service.create(project.getProjectId(), pm, request));
        org.mockito.Mockito.verify(baselineRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void 합의로_새_버전을_만들면_기준선_변경_이벤트가_합의에서_왔음을_표시한다() {
        DocumentVersion version = version(document("합의서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(version));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(0);
        service.createWithNewVersionFromAgreement(project, version, new BaselineChangeRequest(LocalDate.of(2026, 11, 26), "합의 반영"), pm.companyMemberId());
        ArgumentCaptor<BaselineChangedEvent> event = ArgumentCaptor.forClass(BaselineChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertTrue(event.getValue().fromAgreement());
    }

    @Test
    void 일반적인_새_버전은_기준선_변경_이벤트를_합의에서_왔다고_표시하지_않는다() {
        DocumentVersion version = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(version));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(0);
        service.createWithNewVersion(project, version, new BaselineChangeRequest(LocalDate.of(2026, 11, 26), "변경 반영"), pm.companyMemberId());
        ArgumentCaptor<BaselineChangedEvent> event = ArgumentCaptor.forClass(BaselineChangedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertTrue(!event.getValue().fromAgreement());
    }

    private DocumentVersion failed(Document document) {
        DocumentVersion v = version(document, 1, DocumentApprovalStatus.DRAFT);
        v.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EXTRACT, "EXTRACT_FAILED", "추출 실패", false, "v1");
        return v;
    }

    private void inProject(DocumentVersion... versions) {
        when(documentVersionRepository.findAllInProject(anyList(), any(Project.class))).thenAnswer(invocation -> {
            List<UUID> ids = invocation.getArgument(0);
            return java.util.Arrays.stream(versions).filter(v -> ids.contains(v.getDocumentVersionId())).toList();
        });
    }

    @Test
    void 색인_대기_문서는_편입할_수_없고_재시도_완료_후에는_추가할_수_있다() {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(1);
        DocumentVersion pending = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        pending.requestProcessing();
        inProject(pending);
        var inputs = List.of(new BaselineDocumentInput(pending.getDocumentVersionId(), JudgmentRole.REFERENCE));

        var createError = assertThrows(BusinessException.class, () -> service.create(project.getProjectId(), pm,
                new BaselineCreateRequest(inputs, null, null, null, null)));
        var addError = assertThrows(BusinessException.class, () -> service.addDocuments(project.getProjectId(),
                current.getBaselineId(), pm, inputs, null, null));
        assertEquals(ProjectErrorCode.BASELINE_DOCUMENT_NOT_READY, createError.getErrorCode());
        assertEquals(createError.getErrorCode(), addError.getErrorCode());
        var agreementError = assertThrows(BusinessException.class, () -> service.createWithNewVersion(project,
                pending, JudgmentRole.BASELINE, null, "변경 합의", pm.companyMemberId()));
        assertEquals(createError.getErrorCode(), agreementError.getErrorCode());
        var finalAgreementError = assertThrows(BusinessException.class, () -> service.createWithNewVersionFromAgreement(
                project, pending, new BaselineChangeRequest(LocalDate.of(2026, 11, 26), "합의 반영"), pm.companyMemberId()));
        assertEquals(createError.getErrorCode(), finalAgreementError.getErrorCode());
        org.mockito.Mockito.verify(baselineRepository, org.mockito.Mockito.never()).save(any());

        pending.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EXTRACT,
                "EXTRACT_FAILED", "추출 실패", true, "v1");
        var failedError = assertThrows(BusinessException.class, () -> service.addDocuments(project.getProjectId(),
                current.getBaselineId(), pm, inputs, null, null));
        assertEquals(ProjectErrorCode.BASELINE_DOCUMENT_EXTRACTION_FAILED, failedError.getErrorCode());
        pending.requestProcessing();
        pending.markProcessingReady("v1", 1);
        assertEquals(2, service.addDocuments(project.getProjectId(), current.getBaselineId(), pm,
                inputs, null, null).baselineVersionNo());
    }

    @Test
    void 추출에_실패한_문서는_새_기준선에_넣을_수_없다() {
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.empty());
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        DocumentVersion broken = failed(document("기능명세서", DocumentType.FUNCTIONAL_SPEC));
        inProject(contract, broken);
        BusinessException e = assertThrows(BusinessException.class, () -> service.create(project.getProjectId(), pm,
                new BaselineCreateRequest(List.of(new BaselineDocumentInput(contract.getDocumentVersionId(), JudgmentRole.BASELINE),
                        new BaselineDocumentInput(broken.getDocumentVersionId(), JudgmentRole.BASELINE)), null, null, null, null, true)));
        assertEquals(ProjectErrorCode.BASELINE_DOCUMENT_EXTRACTION_FAILED, e.getErrorCode());
    }

    @Test
    void 추출에_실패한_문서는_현재_기준선에_추가할_수_없다() {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        DocumentVersion broken = failed(document("기능명세서", DocumentType.FUNCTIONAL_SPEC));
        inProject(broken);
        BusinessException e = assertThrows(BusinessException.class, () -> service.addDocuments(project.getProjectId(), current.getBaselineId(), pm,
                List.of(new BaselineDocumentInput(broken.getDocumentVersionId(), JudgmentRole.REFERENCE)), null, null, true));
        assertEquals(ProjectErrorCode.BASELINE_DOCUMENT_EXTRACTION_FAILED, e.getErrorCode());
    }

    @Test
    void 이미_기준선에_있던_실패_문서는_새_기준선으로_옮길_수_있다() {
        Baseline current = baseline(1);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(1);
        DocumentVersion broken = failed(document("기능명세서", DocumentType.FUNCTIONAL_SPEC));
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        when(baselineDocumentRepository.findWithVersionByBaseline(current)).thenReturn(List.of(BaselineDocument.create(current, broken)));
        inProject(broken, contract);
        BaselineCreateResponse created = service.create(project.getProjectId(), pm, new BaselineCreateRequest(
                List.of(new BaselineDocumentInput(broken.getDocumentVersionId(), JudgmentRole.BASELINE),
                        new BaselineDocumentInput(contract.getDocumentVersionId(), JudgmentRole.BASELINE)), null, null, null, null));
        assertEquals(2, created.baselineVersionNo());
    }

    private com.weave.global.exception.BusinessException deleteFails(Baseline b) {
        return org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.delete(project.getProjectId(), b.getBaselineId(), pm));
    }

    @Test
    void 현재_기준선과_가장_최근_기준선과_판단에_쓰인_기준선은_삭제할_수_없다() {
        Baseline current = baseline(3);
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(3);
        assertEquals(com.weave.project.exception.ProjectErrorCode.BASELINE_DELETE_BLOCKED, deleteFails(current).getErrorCode());

        Baseline used = baseline(1);
        used.supersede();
        when(changeRequestFacade.baselinesUsedAsEvidence(java.util.List.of(used.getBaselineId()))).thenReturn(java.util.Set.of(used.getBaselineId()));
        deleteFails(used);
        org.junit.jupiter.api.Assertions.assertFalse(used.isDeleted());
    }

    @Test
    void 변경_처리_서비스에_묻지_못하면_과거_기준선도_삭제하지_않는다() {
        Baseline old = baseline(1);
        old.supersede();
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(3);
        when(changeRequestFacade.baselinesUsedAsEvidence(java.util.List.of(old.getBaselineId())))
                .thenThrow(new com.weave.global.exception.BusinessException(com.weave.project.exception.ProjectErrorCode.EXTERNAL_NOT_CONNECTED));
        var e = org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.delete(project.getProjectId(), old.getBaselineId(), pm));
        assertEquals(com.weave.project.exception.ProjectErrorCode.BASELINE_USAGE_UNAVAILABLE, e.getErrorCode());
        org.junit.jupiter.api.Assertions.assertFalse(old.isDeleted());
    }

    @Test
    void 합의로_만든_기준선은_변경_처리_서비스에_묻지_않고_막는다() {
        Baseline agreed = baseline(1);
        org.springframework.test.util.ReflectionTestUtils.setField(agreed, "changeAgreementId", java.util.UUID.randomUUID());
        agreed.supersede();
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(3);
        deleteFails(agreed);
        org.mockito.Mockito.verify(changeRequestFacade, org.mockito.Mockito.never()).baselinesUsedAsEvidence(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 쓰이지_않은_과거_기준선은_휴지통으로_옮기고_복원할_수_있다() {
        Baseline old = baseline(2);
        old.supersede();
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(3);

        service.delete(project.getProjectId(), old.getBaselineId(), pm);
        org.junit.jupiter.api.Assertions.assertTrue(old.isDeleted());

        service.restore(project.getProjectId(), old.getBaselineId(), pm);
        org.junit.jupiter.api.Assertions.assertFalse(old.isDeleted());
    }

    @Test
    void 휴지통의_쓰이지_않은_기준선만_완전_삭제한다() {
        Baseline old = baseline(2);
        old.supersede();
        org.junit.jupiter.api.Assertions.assertThrows(com.weave.global.exception.BusinessException.class,
                () -> service.purge(project.getProjectId(), old.getBaselineId(), pm));
        old.delete(pm.companyMemberId());
        when(baselineDocumentRepository.findWithVersionByBaseline(old)).thenReturn(java.util.List.of());

        service.purge(project.getProjectId(), old.getBaselineId(), pm);

        org.mockito.Mockito.verify(baselineRepository).delete(old);
    }

    @Test
    void 화면이_본_현재_기준선이_그_사이_바뀌었으면_새_기준선을_거절한다() {
        Baseline current = baseline(5);
        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, com.weave.project.entity.enums.BaselineStatus.ACTIVE))
                .thenReturn(Optional.of(current));
        var req = new BaselineCreateRequest(List.of(), List.of(UUID.randomUUID()), null, null, null, null, UUID.randomUUID());

        com.weave.global.exception.BusinessException e = org.junit.jupiter.api.Assertions.assertThrows(
                com.weave.global.exception.BusinessException.class, () -> service.create(project.getProjectId(), pm, req));
        assertEquals(com.weave.project.exception.ProjectErrorCode.BASELINE_OUTDATED, e.getErrorCode());
    }
    @Test
    void internalBaselineLookupPreservesDocumentOrderAndRejectsOtherProject() {
        Baseline baseline = baseline(1);
        DocumentVersion functional = version(document("기능명세서", DocumentType.FUNCTIONAL_SPEC), 1, DocumentApprovalStatus.APPROVED);
        DocumentVersion contract = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        DocumentVersion quotation = version(document("견적서", DocumentType.QUOTATION), 1, DocumentApprovalStatus.APPROVED);
        when(baselineRepository.findByBaselineIdAndProject(baseline.getBaselineId(), project)).thenReturn(Optional.of(baseline));
        when(baselineDocumentRepository.findWithVersionByBaseline(baseline)).thenReturn(List.of(
                BaselineDocument.create(baseline, quotation, JudgmentRole.REFERENCE),
                BaselineDocument.create(baseline, functional, JudgmentRole.BASELINE),
                BaselineDocument.create(baseline, contract, JudgmentRole.BASELINE)));
        when(documentVersionRepository.findLatestVersionNos(project)).thenReturn(List.of());
        assertEquals(List.of("계약서", "기능명세서", "견적서"),
                service.getForInternal(project.getProjectId(), baseline.getBaselineId()).documents().stream()
                        .map(BaselineDetailResponse.BaselineDocumentResponse::documentTitle).toList());
        when(baselineRepository.findByBaselineIdAndProject(baseline.getBaselineId(), project)).thenReturn(Optional.empty());
        assertEquals(ProjectErrorCode.BASELINE_NOT_FOUND, assertThrows(BusinessException.class,
                () -> service.getForInternal(project.getProjectId(), baseline.getBaselineId())).getErrorCode());
    }

    @Test
    void 기준선_상세는_포함_문서수와_검색가능_문서수_실패_문서수를_함께_계산한다() {
        Baseline baseline = baseline(4);
        DocumentVersion readyDoc = version(document("계약서", DocumentType.CONTRACT), 1, DocumentApprovalStatus.APPROVED);
        readyDoc.markProcessingReady("v1", 10);
        DocumentVersion failedDoc = version(document("기능명세서", DocumentType.FUNCTIONAL_SPEC), 1, DocumentApprovalStatus.APPROVED);
        failedDoc.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EMBED, "EMBED_FAILED", "임베딩 실패", true, null);
        when(baselineRepository.findByBaselineIdAndProject(baseline.getBaselineId(), project)).thenReturn(Optional.of(baseline));
        when(baselineDocumentRepository.findWithVersionByBaseline(baseline)).thenReturn(List.of(
                BaselineDocument.create(baseline, readyDoc, JudgmentRole.BASELINE),
                BaselineDocument.create(baseline, failedDoc, JudgmentRole.BASELINE)));
        when(documentVersionRepository.findLatestVersionNos(project)).thenReturn(List.of());

        BaselineDetailResponse detail = service.getForInternal(project.getProjectId(), baseline.getBaselineId());
        assertEquals(2, detail.totalDocumentCount());
        assertEquals(1, detail.searchableDocumentCount());
        assertEquals(1, detail.failedDocumentCount());
    }

    @Test
    void 실패_중복본을_제외하고_정상본만_유지해_새_기준선_v5를_생성하면_v4는_불변으로_남는다() {
        Baseline v4 = baseline(4);
        DocumentVersion ctr = readyVersion("CTR-001", DocumentType.CONTRACT);
        DocumentVersion sow = readyVersion("SOW-001", DocumentType.SOW);
        DocumentVersion quo = readyVersion("QUO-001", DocumentType.QUOTATION);
        DocumentVersion co = readyVersion("CO-001", DocumentType.CHANGE_ORDER);
        DocumentVersion fsp1 = version(document("FSP-001", DocumentType.FUNCTIONAL_SPEC), 1, DocumentApprovalStatus.APPROVED);
        fsp1.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EMBED, "EMBED_FAILED", "임베딩 실패", true, null);
        DocumentVersion doc1 = version(document("DOC-001", DocumentType.OTHER), 1, DocumentApprovalStatus.APPROVED);
        doc1.markProcessingFailed(com.weave.project.entity.enums.ProcessingFailedStage.EMBED, "EMBED_FAILED", "임베딩 실패", true, null);
        DocumentVersion fsp2 = readyVersion("FSP-002", DocumentType.FUNCTIONAL_SPEC);

        when(baselineRepository.findFirstByProjectAndBaselineStatus(project, com.weave.project.entity.enums.BaselineStatus.ACTIVE))
                .thenReturn(Optional.of(v4));
        when(baselineRepository.findMaxVersionNo(project)).thenReturn(4);
        when(baselineDocumentRepository.findWithVersionByBaseline(v4)).thenReturn(List.of(
                BaselineDocument.create(v4, ctr, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, sow, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, quo, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, co, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, fsp1, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, doc1, JudgmentRole.BASELINE),
                BaselineDocument.create(v4, fsp2, JudgmentRole.BASELINE)));

        List<DocumentVersion> kept = List.of(ctr, sow, quo, co, fsp2);
        when(documentVersionRepository.findAllInProject(any(), org.mockito.ArgumentMatchers.eq(project))).thenReturn(kept);
        when(baselineRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(changeRequestFacade.countReanalysisTargets(v4.getBaselineId())).thenReturn(0L);

        List<BaselineDocumentInput> v5Inputs = kept.stream()
                .map(v -> new BaselineDocumentInput(v.getDocumentVersionId(), JudgmentRole.BASELINE))
                .toList();
        BaselineCreateResponse created = service.create(project.getProjectId(), pm,
                new BaselineCreateRequest(v5Inputs, null, null, "실패 중복본 제외", null, null, v4.getBaselineId()));

        assertEquals(5, created.baselineVersionNo());
        assertEquals(com.weave.project.entity.enums.BaselineStatus.SUPERSEDED, v4.getBaselineStatus());
        assertTrue(created.warnings().isEmpty());
    }

    private DocumentVersion readyVersion(String title, DocumentType type) {
        DocumentVersion v = version(document(title, type), 1, DocumentApprovalStatus.APPROVED);
        v.markProcessingReady("v1", 10);
        return v;
    }
}
