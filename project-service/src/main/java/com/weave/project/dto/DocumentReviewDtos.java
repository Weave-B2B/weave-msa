package com.weave.project.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.project.entity.enums.FindingHandlingStatus;
import com.weave.project.integration.ProjectDocumentReviewGateway.DocumentJudgmentRef;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 문서 검토 (#127, 정책 5·6) 요청·응답 */
public final class DocumentReviewDtos {

    private DocumentReviewDtos() {
    }

    /**
     * 검토 요청. 같은 문서의 여러 버전(버전 비교)과 다른 문서(다중 검토)를 함께 넣을 수 있다.
     * asOf: 효력 판단 기준일(없으면 오늘). force=false면 같은 조합의 최신 완료 결과를 다시 쓴다(재검토 필요가 아니면).
     */
    public record CreateRequest(
            @NotEmpty @Size(max = 10) List<@NotNull UUID> documentVersionIds,
            LocalDate asOf,
            boolean force
    ) {
    }

    public record Target(UUID documentVersionId, UUID documentId, String documentTitle, String documentType,
                         String documentSubtype, Integer documentVersionNo, String extractionStatus, Integer pageCount) {
    }

    /** reused: 새로 실행하지 않고 이전 결과를 돌려줬는지. needsReReview: 대상 문서에 더 새 버전이 생겼는지 */
    public record ReviewResponse(UUID documentReviewId, String status, boolean reused, boolean needsReReview,
                                 LocalDate asOf, int pageCount, List<Target> targets, String errorCode, boolean retryable,
                                 UUID requestedBy, OffsetDateTime requestedAt, OffsetDateTime completedAt,
                                 JsonNode coverage, JsonNode unchecked, List<FindingResponse> findings) {
    }

    /** targets: 검토 대상 (화면이 버전 비교/다중 검토를 구별하고 문서 이름을 보여 줄 때 쓴다) */
    public record ReviewSummary(UUID documentReviewId, String status, boolean needsReReview, int targetCount,
                                int findingCount, OffsetDateTime requestedAt, OffsetDateTime completedAt, List<Target> targets) {
    }

    public record FindingResponse(UUID findingId, int findingNo, String type, String source, String change, String title,
                                  String explanation, String confidence, List<String> itemKeys,
                                  String handlingStatus, String handlingNote, UUID handledBy, OffsetDateTime handledAt) {
    }

    public record FindingHandleRequest(@NotNull FindingHandlingStatus handlingStatus, @Size(max = 2000) String note) {
    }

    public record JudgmentRefsResponse(List<DocumentJudgmentRef> judgments) {
    }

    /** AI 워커 내부 조회: 대상 문서·청크와 관련 기존 AI 판단 */
    public record InternalReviewSource(UUID documentReviewId, UUID projectId, LocalDate asOf, List<Target> documents,
                                       List<InternalBaselineChunksResponse.Chunk> chunks,
                                       List<DocumentJudgmentRef> priorJudgments) {
    }
}
