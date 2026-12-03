package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.weave.project.integration.ProjectDocumentReviewGateway;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.DocumentReviewDtos.CreateRequest;
import com.weave.project.dto.DocumentReviewDtos.ReviewResponse;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentReview;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentReviewFindingRepository;
import com.weave.project.repository.DocumentReviewRepository;
import com.weave.project.repository.DocumentVersionRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

class DocumentReviewServiceTest {

    private final DocumentReviewRepository reviewRepository = mock(DocumentReviewRepository.class);
    private final DocumentReviewFindingRepository findingRepository = mock(DocumentReviewFindingRepository.class);
    private final DocumentVersionRepository versionRepository = mock(DocumentVersionRepository.class);
    private final DocumentChunkRepository chunkRepository = mock(DocumentChunkRepository.class);
    private final ProjectAccessChecker accessChecker = mock(ProjectAccessChecker.class);
    private final ProjectDocumentReviewGateway reviewGateway = mock(ProjectDocumentReviewGateway.class);
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-27T03:00:00Z"), ZoneOffset.UTC);
    private final CurrentMember pm = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.PM);
    private final List<DocumentReview> saved = new ArrayList<>();
    private DocumentReviewService service;
    private Project project;

    @BeforeEach
    void setUp() {
        service = new DocumentReviewService(reviewRepository, findingRepository, versionRepository, chunkRepository,
                accessChecker, reviewGateway, new DocumentJudgmentRefReader(chunkRepository, versionRepository, reviewGateway), objectMapper, clock);
        project = Project.create(pm.companyId(), "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null, "KRW",
                pm.companyMemberId());
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        when(accessChecker.getProjectForDocumentReview(eq(project.getProjectId()), any(), anyBoolean())).thenReturn(project);
        // 실제 JPA처럼 merge된 다른 객체를 돌려준다 (넘긴 객체에 한 변경은 저장되지 않음)
        when(reviewRepository.saveAndFlush(any(DocumentReview.class))).thenAnswer(i -> {
            DocumentReview given = i.getArgument(0);
            DocumentReview managed = DocumentReview.queued(given.getProjectId(), given.getTargetKey(), given.getTargets(),
                    given.getAsOf(), given.getPageCount(), given.getRequestedBy(), given.getRequestedAt());
            ReflectionTestUtils.setField(managed, "documentReviewId", given.getDocumentReviewId());
            saved.add(managed);
            return managed;
        });
        when(reviewGateway.requestDocumentReview(any(), any(), any())).thenReturn(new ProjectDocumentReviewGateway.AiJob(UUID.randomUUID(), "QUEUED"));
        when(chunkRepository.findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                anyList(), anyString())).thenReturn(List.of());
    }

    private DocumentVersion version(Document document, int no, boolean ready) {
        DocumentVersion v = DocumentVersion.create(document, mock(FileObject.class), no, DocumentApprovalStatus.APPROVED, null,
                pm.companyMemberId());
        ReflectionTestUtils.setField(v, "documentVersionId", UUID.randomUUID());
        if (ready) {
            v.markProcessingReady("v1", 3);
        }
        return v;
    }

    private Document document(String title, DocumentType type) {
        Document d = Document.create(project, title, type, type.codePrefix() + "-001", pm.companyMemberId());
        ReflectionTestUtils.setField(d, "documentId", UUID.randomUUID());
        return d;
    }

    private void inProject(DocumentVersion... versions) {
        when(versionRepository.findAllInProject(anyList(), any(Project.class))).thenAnswer(i -> {
            List<UUID> ids = i.getArgument(0);
            return java.util.Arrays.stream(versions).filter(v -> ids.contains(v.getDocumentVersionId())).toList();
        });
        when(versionRepository.findAllById(anyCollection())).thenAnswer(i -> List.of(versions));
        when(versionRepository.findLatestByDocuments(anyCollection())).thenAnswer(i -> List.of(versions));
    }

    @Test @DisplayName("검토를 요청하면 큐에 보내고 대상 조합으로 키를 만든다")
    void queuesReviewAndBuildsTargetKey() {
        Document contract = document("계약서", DocumentType.CONTRACT);
        DocumentVersion v1 = version(contract, 1, true);
        DocumentVersion v2 = version(contract, 2, true);
        inProject(v1, v2);

        ReviewResponse res = service.request(project.getProjectId(), pm,
                new CreateRequest(List.of(v1.getDocumentVersionId(), v2.getDocumentVersionId()), LocalDate.of(2026, 11, 1), false));

        assertThat(res.status()).isEqualTo("QUEUED");
        assertThat(res.reused()).isFalse();
        assertThat(res.targets()).hasSize(2);
        assertThat(saved.get(0).getTargetKey()).isEqualTo(DocumentReviewService.targetKey(
                List.of(v2.getDocumentVersionId(), v1.getDocumentVersionId()), LocalDate.of(2026, 11, 1)));
        verify(reviewGateway).requestDocumentReview(eq(saved.get(0).getDocumentReviewId()), eq(pm.companyMemberId()), any(JsonNode.class));
        assertThat(saved.get(0).getAiAnalysisId()).isNotNull();
    }

    @Test @DisplayName("기준일이 없으면 한국 날짜 오늘을 사용한다")
    void usesKoreanDateWhenAsOfMissing() {
        DocumentVersion v = version(document("SOW", DocumentType.SOW), 1, true);
        inProject(v);
        ReviewResponse res = service.request(project.getProjectId(), pm, new CreateRequest(List.of(v.getDocumentVersionId()), null, false));
        assertThat(res.asOf()).isEqualTo(LocalDate.of(2026, 11, 27));
    }

    @Test @DisplayName("중복 대상과 다른 프로젝트와 색인 미완료를 거절한다")
    void rejectsInvalidTargets() {
        DocumentVersion ready = version(document("SOW", DocumentType.SOW), 1, true);
        DocumentVersion notReady = version(document("견적서", DocumentType.QUOTATION), 1, false);
        inProject(ready, notReady);
        UUID id = ready.getDocumentVersionId();

        assertCode(() -> service.request(project.getProjectId(), pm, new CreateRequest(List.of(id, id), null, false)),
                ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
        assertCode(() -> service.request(project.getProjectId(), pm, new CreateRequest(List.of(UUID.randomUUID()), null, false)),
                ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
        assertCode(() -> service.request(project.getProjectId(), pm,
                new CreateRequest(List.of(notReady.getDocumentVersionId()), null, false)), ProjectErrorCode.DOCUMENT_REVIEW_NOT_PROCESSED);
    }

    @Test @DisplayName("합계 200쪽 초과를 거절한다")
    void rejectsMoreThanTwoHundredPages() {
        DocumentVersion v = version(document("명세서", DocumentType.FUNCTIONAL_SPEC), 1, true);
        inProject(v);
        DocumentChunk chunk = mock(DocumentChunk.class);
        when(chunk.getDocumentVersion()).thenReturn(v);
        when(chunk.getPageEnd()).thenReturn(201);
        when(chunkRepository.findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                anyList(), anyString())).thenReturn(List.of(chunk));

        assertCode(() -> service.request(project.getProjectId(), pm, new CreateRequest(List.of(v.getDocumentVersionId()), null, false)),
                ProjectErrorCode.DOCUMENT_REVIEW_LIMIT_EXCEEDED);
    }

    @Test @DisplayName("실행 중인 동일 조합은 거절하고 완료 결과는 재사용한다")
    void resumesRunningAndReusesCompletedReview() {
        DocumentVersion v = version(document("SOW", DocumentType.SOW), 1, true);
        inProject(v);
        LocalDate asOf = LocalDate.of(2026, 11, 1);
        String key = DocumentReviewService.targetKey(List.of(v.getDocumentVersionId()), asOf);
        DocumentReview running = DocumentReview.queued(project.getProjectId(), key, "[]", asOf, 1, pm.companyMemberId(),
                java.time.OffsetDateTime.now(clock));
        when(reviewRepository.findByProjectIdAndTargetKeyOrderByRequestedAtDesc(project.getProjectId(), key)).thenReturn(List.of(running));
        CreateRequest req = new CreateRequest(List.of(v.getDocumentVersionId()), asOf, false);
        var resumed = service.request(project.getProjectId(), pm, req);
        assertThat(resumed.documentReviewId()).isEqualTo(running.getDocumentReviewId());
        assertThat(resumed.status()).isEqualTo("QUEUED");
        verify(reviewRepository, never()).saveAndFlush(any());
        var forced = service.request(project.getProjectId(), pm, new CreateRequest(List.of(v.getDocumentVersionId()), asOf, true));
        assertThat(forced.documentReviewId()).isEqualTo(running.getDocumentReviewId());

        String targets = "[{\"documentVersionId\":\"" + v.getDocumentVersionId() + "\",\"documentId\":\""
                + v.getDocument().getDocumentId() + "\",\"documentVersionNo\":1}]";
        DocumentReview done = DocumentReview.queued(project.getProjectId(), key, targets, asOf, 1, pm.companyMemberId(),
                java.time.OffsetDateTime.now(clock));
        done.complete(null, null, java.time.OffsetDateTime.now(clock));
        when(reviewRepository.findByProjectIdAndTargetKeyOrderByRequestedAtDesc(project.getProjectId(), key)).thenReturn(List.of(done));
        ReviewResponse reused = service.request(project.getProjectId(), pm, req);
        assertThat(reused.reused()).isTrue();
        assertThat(reused.documentReviewId()).isEqualTo(done.getDocumentReviewId());
        verify(reviewGateway, never()).requestDocumentReview(any(), any(), any());

        // force면 새로 실행
        assertThat(service.request(project.getProjectId(), pm, new CreateRequest(req.documentVersionIds(), asOf, true)).reused()).isFalse();
    }

    @Test @DisplayName("대상 문서에 새 버전이 생기면 재검토가 필요하다")
    void detectsNewDocumentVersion() {
        Document doc = document("계약서", DocumentType.CONTRACT);
        DocumentVersion v1 = version(doc, 1, true);
        DocumentVersion v2 = version(doc, 2, true);
        when(versionRepository.findAllById(anyCollection())).thenReturn(List.of(v1));
        when(versionRepository.findLatestByDocuments(anyCollection())).thenReturn(List.of(v2));
        String targets = "[{\"documentVersionId\":\"" + v1.getDocumentVersionId() + "\",\"documentId\":\"" + doc.getDocumentId()
                + "\",\"documentVersionNo\":1}]";
        DocumentReview review = DocumentReview.queued(project.getProjectId(), "k", targets, LocalDate.of(2026, 11, 1), 1,
                pm.companyMemberId(), java.time.OffsetDateTime.now(clock));
        assertThat(service.needsReReview(review)).isTrue();

        when(versionRepository.findLatestByDocuments(anyCollection())).thenReturn(List.of(v1));
        assertThat(service.needsReReview(review)).isFalse();
        // 검토 전부터 있던 V2로는 재검토 필요가 아니다 (일부러 이전 버전을 검토한 경우)
        ReflectionTestUtils.setField(v2, "createdAt", review.getRequestedAt().minusDays(1));
        when(versionRepository.findLatestByDocuments(anyCollection())).thenReturn(List.of(v2));
        assertThat(service.needsReReview(review)).isFalse();
        ReflectionTestUtils.setField(v2, "createdAt", review.getRequestedAt().plusMinutes(5));
        assertThat(service.needsReReview(review)).isTrue();
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ProjectErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode()).isEqualTo(code));
    }

    @Test
    void 휴지통으로_옮긴_문서는_검토할_수_없다() {
        Document d = document("옛 SOW", DocumentType.SOW);
        DocumentVersion v = version(d, 1, true);
        d.delete(pm.companyMemberId());
        inProject(v);

        assertCode(() -> service.request(project.getProjectId(), pm, new CreateRequest(List.of(v.getDocumentVersionId()), null, false)),
                ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
    }
}
