package com.weave.project.service;

import com.weave.global.auth.*;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.PresignedUrl;
import com.weave.project.dto.FileUploadUrlRequest;
import com.weave.project.entity.*;
import com.weave.project.entity.enums.*;
import com.weave.project.repository.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImpactWorkbookTest {
    final UUID projectId = UUID.randomUUID();
    final CurrentMember pm = new CurrentMember(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(), CompanyRole.PM);
    Project project;
    @BeforeEach void setup() {
        project = Project.create(pm.companyId(),"모노마켓","모노마켓",ContractType.FIXED_PRICE,null,null,"KRW",pm.companyMemberId());
        ReflectionTestUtils.setField(project,"projectId",projectId);
    }
    DocumentVersion version() {
        var f=FileObject.createPending(pm.companyId(),project,"key","schedule.xlsx",FileObjectService.XLSX_MIME,100,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK,pm.companyMemberId());
        var d=Document.create(project,"일정",DocumentType.IMPACT_WORKBOOK,"IMP-001",pm.companyMemberId());
        return DocumentVersion.create(d,f,1,DocumentApprovalStatus.APPROVED,null,pm.companyMemberId());
    }
    @Test void 원본은_색인준비완료가_아니고_색인재시도를_차단한다() {
        var v=version(); assertEquals(ProcessingStatus.STORED,v.getExtractionStatus());
        assertFalse(v.isProcessingReady()); assertFalse(v.isRetryable());
        assertThrows(IllegalStateException.class,v::requestProcessing);
        var publisher=mock(ApplicationEventPublisher.class);
        new DocumentIngestRequester(publisher).request(v);
        verifyNoInteractions(publisher);
    }
    @Test void 원본에_색인콜백을_적용해_청크로_만들수_없다() {
        var repo=mock(DocumentVersionRepository.class); var importer=mock(IngestManifestImporter.class);
        UUID vid=UUID.randomUUID(); when(repo.findById(vid)).thenReturn(Optional.of(version()));
        var service=new DocumentProcessingService(repo,mock(DocumentService.class),mock(DocumentIngestRequester.class),mock(ProjectAccessChecker.class),importer);
        assertThrows(BusinessException.class,()->service.applyIngestResult(vid,null));
        verifyNoInteractions(importer);
    }
    @Test void 엑셀은_전용파일용도와_MIME와_크기제한을_확인한다() {
        var repo=mock(FileObjectRepository.class); var storage=mock(ObjectStorage.class); var access=mock(ProjectAccessChecker.class);
        var service=new FileObjectService(repo,storage,access,mock(com.weave.project.repository.DocumentVersionRepository.class));
        when(access.getProjectAsPm(projectId,pm)).thenReturn(project);   // 문서함 문서(엑셀 포함)는 PM만 업로드 URL을 받는다
        when(repo.save(any())).thenAnswer(a->a.getArgument(0));
        when(storage.presignUpload(anyString(),anyString())).thenReturn(new PresignedUrl("url",Instant.now()));
        service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.xlsx",FileObjectService.XLSX_MIME,100L,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK));
        assertThrows(BusinessException.class,()->service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.xlsx",FileObjectService.XLSX_MIME,100L,"a".repeat(64),FilePurpose.CONTRACT_DOCUMENT)));
        assertThrows(BusinessException.class,()->service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.pdf","application/pdf",100L,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK)));
        assertThrows(BusinessException.class,()->service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.xlsx",FileObjectService.XLSX_MIME,10_485_761L,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK)));
    }
    FileObjectService uploadServiceWith(DocumentVersionRepository versions) {
        var repo=mock(FileObjectRepository.class); var storage=mock(ObjectStorage.class); var access=mock(ProjectAccessChecker.class);
        when(access.getProjectAsPm(projectId,pm)).thenReturn(project);
        when(repo.save(any())).thenAnswer(a->a.getArgument(0));
        when(storage.presignUpload(anyString(),anyString())).thenReturn(new PresignedUrl("url",Instant.now()));
        return new FileObjectService(repo,storage,access,versions);
    }
    FileUploadUrlRequest sameWorkbook() {
        return new FileUploadUrlRequest("schedule.xlsx",FileObjectService.XLSX_MIME,100L,"a".repeat(64),FilePurpose.IMPACT_WORKBOOK);
    }
    @Test void 추출에_실패한_같은_파일은_다시_업로드_URL을_받는다() {   // #91
        var versions=mock(DocumentVersionRepository.class); var failed=version();
        failed.markProcessingFailed(ProcessingFailedStage.EXTRACT,"EXTRACT_FAILED","실패",true,null);
        when(versions.findSameFileInProject(project,"a".repeat(64))).thenReturn(List.of(failed));
        assertDoesNotThrow(()->uploadServiceWith(versions).issueUploadUrl(projectId,pm,sameWorkbook()));
    }
    @Test void 정상_처리된_같은_파일은_업로드를_막는다() {
        var versions=mock(DocumentVersionRepository.class);
        when(versions.findSameFileInProject(project,"a".repeat(64))).thenReturn(List.of(version()));
        var e=assertThrows(BusinessException.class,()->uploadServiceWith(versions).issueUploadUrl(projectId,pm,sameWorkbook()));
        assertEquals(com.weave.project.exception.ProjectErrorCode.DOCUMENT_DUPLICATE_FILE,e.getErrorCode());
    }
    @Test void 휴지통의_같은_파일은_추출에_실패했어도_복원을_안내한다() {
        var versions=mock(DocumentVersionRepository.class); var failed=version();
        failed.markProcessingFailed(ProcessingFailedStage.EXTRACT,"EXTRACT_FAILED","실패",true,null);
        failed.getDocument().delete(pm.companyMemberId());
        when(versions.findSameFileInProject(project,"a".repeat(64))).thenReturn(List.of(failed));
        var e=assertThrows(BusinessException.class,()->uploadServiceWith(versions).issueUploadUrl(projectId,pm,sameWorkbook()));
        assertTrue(e.getMessage().contains("휴지통"));
    }
    @Test void 문서함_문서는_PM만_업로드_URL을_받고_요청_첨부는_멤버도_받는다() {
        var repo=mock(FileObjectRepository.class); var storage=mock(ObjectStorage.class); var access=mock(ProjectAccessChecker.class);
        var service=new FileObjectService(repo,storage,access,mock(com.weave.project.repository.DocumentVersionRepository.class));
        when(access.getProjectAsPm(projectId,pm)).thenThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN));
        when(access.getProjectAsMember(projectId,pm)).thenReturn(project);
        when(repo.save(any())).thenAnswer(a->a.getArgument(0));
        when(storage.presignUpload(anyString(),anyString())).thenReturn(new PresignedUrl("url",Instant.now()));
        assertThrows(BusinessException.class,()->service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.pdf","application/pdf",100L,"b".repeat(64),FilePurpose.CONTRACT_DOCUMENT)));
        assertThrows(BusinessException.class,()->service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.xlsx",FileObjectService.XLSX_MIME,100L,"b".repeat(64),FilePurpose.IMPACT_WORKBOOK)));
        service.issueUploadUrl(projectId,pm,new FileUploadUrlRequest("a.pdf","application/pdf",100L,null,FilePurpose.REQUEST_ATTACHMENT));
    }
    @Test void 메타데이터는_승인된_유효한_원본만_조회하고_없으면_null이다() {
        var repo=mock(DocumentVersionRepository.class); var service=new ImpactWorkbookService(repo);
        when(repo.findImpactWorkbooks(eq(projectId),eq(DocumentType.IMPACT_WORKBOOK),eq(DocumentApprovalStatus.APPROVED),eq(ProcessingStatus.STORED),any(),any())).thenReturn(List.of(version()));
        assertEquals("key",service.current(projectId).workbook().objectKey());
        assertEquals(FileObjectService.XLSX_MIME,service.current(projectId).workbook().mimeType());
        when(repo.findImpactWorkbooks(any(),any(),any(),any(),any(),any())).thenReturn(List.of());
        assertNull(service.current(projectId).workbook());
    }
}
