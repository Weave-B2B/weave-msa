package com.weave.project.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.project.integration.ProjectDocumentReviewGateway;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.dto.DocumentReviewDtos.CreateRequest;
import com.weave.project.dto.DocumentReviewDtos.FindingHandleRequest;
import com.weave.project.dto.DocumentReviewDtos.FindingResponse;
import com.weave.project.dto.DocumentReviewDtos.InternalReviewSource;
import com.weave.project.dto.DocumentReviewDtos.JudgmentRefsResponse;
import com.weave.project.dto.DocumentReviewDtos.ReviewResponse;
import com.weave.project.dto.DocumentReviewDtos.ReviewSummary;
import com.weave.project.dto.DocumentReviewDtos.Target;
import com.weave.project.dto.InternalBaselineChunksResponse;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentReview;
import com.weave.project.entity.DocumentReviewFinding;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentReviewFindingRepository;
import com.weave.project.repository.DocumentReviewRepository;
import com.weave.project.repository.DocumentVersionRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 문서 검토 실행·결과 (#127, 정책 5·6).
 * - 실행: PM·관리자. 대상 1~10개 버전, 합계 200쪽. 같은 조합(대상 버전+기준일)은 동시에 하나만 실행.
 * - 결과 재사용: 같은 조합의 최신 완료 결과가 있고 재검토 필요가 아니면 새로 실행하지 않는다(force로 다시 실행).
 * - 재검토 필요: 대상 문서에 검토한 버전보다 새 버전이 생김.
 * AI 실행은 공통 ai_analysis(DOC_REVIEW)로 큐에 보낸다. ai_analysis의 대상 ID(review_version_id)에는 검토 ID를 넣는다.
 */
@Service
@RequiredArgsConstructor
public class DocumentReviewService {

    public static final String ANALYSIS_TYPE = "DOC_REVIEW";
    static final int MAX_DOCUMENTS = 10;
    static final int MAX_PAGES = 200;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    private final DocumentReviewRepository reviewRepository;
    private final DocumentReviewFindingRepository findingRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final DocumentChunkRepository documentChunkRepository;
    private final ProjectAccessChecker accessChecker;
    private final ProjectDocumentReviewGateway documentReviewGateway;
    private final DocumentJudgmentRefReader documentJudgmentRefReader;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public ReviewResponse request(UUID projectId, CurrentMember member, CreateRequest req) {
        Project project = accessChecker.getProjectForDocumentReview(projectId, member, true);
        List<UUID> ids = req.documentVersionIds();
        if (ids == null || ids.isEmpty() || new HashSet<>(ids).size() != ids.size()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
        }
        if (ids.size() > MAX_DOCUMENTS) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_LIMIT_EXCEEDED);
        }
        Map<UUID, DocumentVersion> found = documentVersionRepository.findAllInProject(ids, project).stream()
                .collect(Collectors.toMap(DocumentVersion::getDocumentVersionId, Function.identity()));
        if (found.size() != ids.size() || found.values().stream().anyMatch(v -> v.getDocument().isDeleted())) {
            // 삭제(휴지통)한 문서는 검토할 수 없다
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
        }
        List<DocumentVersion> versions = ids.stream().map(found::get).toList();
        if (versions.stream().anyMatch(v -> !v.isProcessingReady())) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_NOT_PROCESSED);
        }
        Map<UUID, Integer> pages = pageCounts(versions);
        int pageCount = pages.values().stream().mapToInt(Integer::intValue).sum();
        if (pageCount > MAX_PAGES) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_LIMIT_EXCEEDED);
        }
        LocalDate asOf = req.asOf() != null ? req.asOf() : LocalDate.now(clock.withZone(BUSINESS_ZONE));
        String targetKey = targetKey(ids, asOf);

        List<DocumentReview> same = reviewRepository.findByProjectIdAndTargetKeyOrderByRequestedAtDesc(projectId, targetKey);
        // 같은 조합이 이미 진행 중이면 새로 만들지 않고 그 검토를 돌려준다(화면을 나갔다 다시 들어와도 진행 상황을 이어 본다)
        var running = same.stream().filter(r -> r.getReviewStatus().isRunning()).findFirst();
        if (running.isPresent()) {
            return toResponse(running.get(), false);
        }
        if (!req.force()) {
            for (DocumentReview prior : same) {
                if (prior.getReviewStatus() == com.weave.project.entity.enums.DocumentReviewStatus.COMPLETED) {
                    if (!needsReReview(prior)) {
                        return toResponse(prior, true);
                    }
                    break;
                }
            }
        }

        List<Target> targets = versions.stream().map(v -> target(v, pages.get(v.getDocumentVersionId()))).toList();
        DocumentReview review = DocumentReview.queued(projectId, targetKey, write(objectMapper.valueToTree(targets)), asOf,
                pageCount, member.companyMemberId(), OffsetDateTime.now(clock));
        try {
            // ID를 직접 넣는 엔티티라 save가 merge로 처리된다. 이후 변경은 돌려받은(관리되는) 객체에 해야 저장된다
            review = reviewRepository.saveAndFlush(review);
        } catch (DataIntegrityViolationException e) {
            // 동시에 같은 조합을 요청함 (uk_document_review_running)
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_ALREADY_RUNNING);
        }
        ProjectDocumentReviewGateway.AiJob job = documentReviewGateway.requestDocumentReview(review.getDocumentReviewId(),
                member.companyMemberId(), aiInput(review, targets));
        review.attachAnalysis(job.aiAnalysisId());
        return toResponse(review, false);
    }

    @Transactional(readOnly = true)
    public ReviewResponse get(UUID projectId, UUID reviewId, CurrentMember member) {
        accessChecker.getProjectForDocumentReview(projectId, member, false);
        return toResponse(require(projectId, reviewId), false);
    }

    @Transactional(readOnly = true)
    public List<ReviewSummary> list(UUID projectId, CurrentMember member) {
        accessChecker.getProjectForDocumentReview(projectId, member, false);
        return reviewRepository.findTop20ByProjectIdOrderByRequestedAtDesc(projectId).stream()
                .map(r -> {
                    List<Target> targets = targets(r);
                    return new ReviewSummary(r.getDocumentReviewId(), r.getReviewStatus().name(), needsReReview(r),
                            targets.size(), findingRepository.findByDocumentReviewIdOrderByFindingNoAsc(r.getDocumentReviewId()).size(),
                            r.getRequestedAt(), r.getCompletedAt(), targets);
                })
                .toList();
    }

    @Transactional
    public FindingResponse handleFinding(UUID projectId, UUID reviewId, UUID findingId, CurrentMember member,
                                         FindingHandleRequest req) {
        accessChecker.getProjectForDocumentReview(projectId, member, true);
        require(projectId, reviewId);
        DocumentReviewFinding finding = findingRepository.findByDocumentReviewFindingIdAndDocumentReviewId(findingId, reviewId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_FINDING_NOT_FOUND));
        finding.handle(req.handlingStatus(), req.note(), member.companyMemberId(), OffsetDateTime.now(clock));
        return toFinding(finding);
    }

    /** 문서 버전을 근거로 쓴 기존 AI 판정 (관련 AI 판단 화면) */
    @Transactional(readOnly = true)
    public JudgmentRefsResponse judgmentRefs(UUID projectId, UUID documentVersionId, CurrentMember member) {
        Project project = accessChecker.getProjectForDocumentReview(projectId, member, false);
        if (documentVersionRepository.findAllInProject(List.of(documentVersionId), project).isEmpty()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_TARGET_INVALID);
        }
        return new JudgmentRefsResponse(documentJudgmentRefReader.read(projectId, List.of(documentVersionId)));
    }

    /** AI 워커 내부 조회 (서비스 토큰) */
    @Transactional(readOnly = true)
    public InternalReviewSource source(UUID reviewId) {
        DocumentReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_NOT_FOUND));
        List<Target> targets = targets(review);
        List<UUID> ids = targets.stream().map(Target::documentVersionId).toList();
        List<DocumentVersion> versions = documentVersionRepository.findAllById(ids);
        List<InternalBaselineChunksResponse.Chunk> chunks = versions.isEmpty() ? List.of()
                : documentChunkRepository.findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                        versions, DocumentChunk.ORIGIN_AI_INDEX).stream()
                .filter(c -> c.getExtractionVersion() == null
                        || Objects.equals(c.getExtractionVersion(), c.getDocumentVersion().getExtractionVersion()))
                .map(InternalBaselineChunksResponse.Chunk::from).toList();
        return new InternalReviewSource(review.getDocumentReviewId(), review.getProjectId(), review.getAsOf(), targets, chunks,
                documentJudgmentRefReader.read(review.getProjectId(), ids));
    }

    // ---- 내부 ----

    boolean needsReReview(DocumentReview review) {
        List<Target> targets = targets(review);
        Map<UUID, Integer> reviewed = new LinkedHashMap<>();
        targets.forEach(t -> reviewed.merge(t.documentId(), t.documentVersionNo(), Math::max));
        List<DocumentVersion> versions = documentVersionRepository.findAllById(
                targets.stream().map(Target::documentVersionId).toList());
        Collection<Document> documents = versions.stream().map(DocumentVersion::getDocument).distinct().toList();
        if (documents.isEmpty()) {
            return false;
        }
        return documentVersionRepository.findLatestByDocuments(documents).stream()
                // 검토한 버전보다 새 버전이 있고, 그 버전이 검토를 요청한 "뒤에" 등록됐을 때만 재검토 필요.
                // 일부러 이전 버전으로 검토한 경우(검토 전부터 최신 버전이 있었음)는 재검토 대상이 아니다 (QA F-중간4)
                .anyMatch(latest -> latest.getDocumentVersionNo() > reviewed.getOrDefault(latest.getDocument().getDocumentId(),
                        Integer.MAX_VALUE)
                        && (latest.getCreatedAt() == null || review.getRequestedAt() == null || latest.getCreatedAt().isAfter(review.getRequestedAt())));
    }

    private Map<UUID, Integer> pageCounts(List<DocumentVersion> versions) {
        Map<UUID, Integer> pages = new LinkedHashMap<>();
        versions.forEach(v -> pages.put(v.getDocumentVersionId(), 0));
        documentChunkRepository.findByDocumentVersionInAndChunkOriginOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                versions, DocumentChunk.ORIGIN_AI_INDEX).forEach(c -> {
                    Integer page = c.getPageEnd() != null ? c.getPageEnd() : c.getPageNumber();
                    if (page != null) {
                        pages.merge(c.getDocumentVersion().getDocumentVersionId(), page, Math::max);
                    }
                });
        return pages;
    }

    private JsonNode aiInput(DocumentReview review, List<Target> targets) {
        ObjectNode input = objectMapper.createObjectNode();
        input.put("document_review_id", review.getDocumentReviewId().toString());
        input.put("project_id", review.getProjectId().toString());
        input.put("as_of", review.getAsOf().toString());
        // 원문(청크)·기존 판단은 크기가 커서 큐 메시지에 넣지 않는다. 워커가 내부 API로 읽는다
        input.put("source_path", "/internal/v1/document-reviews/" + review.getDocumentReviewId() + "/source");
        input.set("documents", objectMapper.valueToTree(targets));
        return input;
    }

    private static Target target(DocumentVersion v, Integer pages) {
        Document d = v.getDocument();
        return new Target(v.getDocumentVersionId(), d.getDocumentId(), d.getDocumentTitle(), d.getDocumentType().name(),
                d.getDocumentSubtype() == null ? null : d.getDocumentSubtype().name(), v.getDocumentVersionNo(),
                v.getExtractionStatus().name(), pages);
    }

    static String targetKey(List<UUID> ids, LocalDate asOf) {
        String joined = ids.stream().map(UUID::toString).sorted().collect(Collectors.joining(",")) + "|" + asOf;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(64);
            for (byte b : hash) {
                out.append(String.format("%02x", b));
            }
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private DocumentReview require(UUID projectId, UUID reviewId) {
        return reviewRepository.findByDocumentReviewIdAndProjectId(reviewId, projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_REVIEW_NOT_FOUND));
    }

    private ReviewResponse toResponse(DocumentReview r, boolean reused) {
        List<FindingResponse> findings = findingRepository.findByDocumentReviewIdOrderByFindingNoAsc(r.getDocumentReviewId())
                .stream().map(this::toFinding).toList();
        return new ReviewResponse(r.getDocumentReviewId(), r.getReviewStatus().name(), reused, needsReReview(r), r.getAsOf(),
                r.getPageCount(), targets(r), r.getErrorCode(), r.isRetryable(), r.getRequestedBy(), r.getRequestedAt(),
                r.getCompletedAt(), read(r.getCoverage()), read(r.getUnchecked()), findings);
    }

    private FindingResponse toFinding(DocumentReviewFinding f) {
        List<String> keys;
        try {
            keys = objectMapper.readValue(f.getItemKeys(), new TypeReference<>() { });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 항목 키가 올바르지 않습니다.", e);
        }
        return new FindingResponse(f.getDocumentReviewFindingId(), f.getFindingNo(), f.getFindingType(), f.getFindingSource(),
                f.getChangeKind(), f.getTitle(), f.getExplanation(), f.getConfidence(), keys, f.getHandlingStatus().name(),
                f.getHandlingNote(), f.getHandledBy(), f.getHandledAt());
    }

    private List<Target> targets(DocumentReview r) {
        List<Target> stored;
        try {
            stored = objectMapper.readValue(r.getTargets(), new TypeReference<>() { });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 검토 대상이 올바르지 않습니다.", e);
        }
        // 문서 이름은 검토 뒤에 바뀔 수 있어(새 버전 파일 이름 따라가기) 지금 이름으로 보여 준다. 버전·쪽수는 검토 당시 값 그대로
        Map<UUID, String> titles = documentVersionRepository.findAllById(stored.stream().map(Target::documentVersionId).toList()).stream()
                .collect(Collectors.toMap(DocumentVersion::getDocumentVersionId, v -> v.getDocument().getDocumentTitle(), (x, y) -> x));
        return stored.stream().map(t -> !titles.containsKey(t.documentVersionId()) ? t
                : new Target(t.documentVersionId(), t.documentId(), titles.get(t.documentVersionId()), t.documentType(), t.documentSubtype(),
                        t.documentVersionNo(), t.extractionStatus(), t.pageCount())).toList();
    }

    private String write(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonNode read(String value) {
        try {
            return value == null ? null : objectMapper.readTree(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
