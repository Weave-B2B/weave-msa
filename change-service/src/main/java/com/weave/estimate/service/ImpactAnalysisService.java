package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.estimate.dto.ImpactAnalysisDtos.ImpactAnalysisRequestResponse;
import com.weave.estimate.dto.ImpactAnalysisDtos.ImpactAnalysisStatusResponse;
import com.weave.estimate.dto.ImpactAnalysisDtos.EstimateApplicationStatus;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.facade.ScopeFacade;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D 영향 산정(Agent 3) 단독 실행. 현재 검토 버전의 DB 항목·가장 최근 완료 범위 분석(C)·PM 판단·현재 단가표로
 * Agent3Input을 만들어 G(ai_analysis, IMPACT)에 넘긴다. AI 서버 전송과 결과 수신은 G가 맡고, 결과는
 * ImpactAnalysisResultHandler가 견적 라인(estimate_line)으로 동기화한다.
 *
 * 산정 대상은 PM 판단(없으면 AI 판정)이 범위 밖(out_of_scope)인 항목이다 (AI 스키마 PMReview 규칙).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ImpactAnalysisService {

    static final String IMPACT = "IMPACT";
    static final String SCOPE = "SCOPE";
    static final String COMPLETED = "COMPLETED";
    static final String FAILED = "FAILED";

    private final EstimateAuthorizationGateway authorizationGateway;
    private final ChangeRequestFacade changeRequestFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final EstimateProjectGateway projectFacade;
    private final ScopeFacade scopeFacade;
    private final ObjectMapper objectMapper;

    @Transactional
    public ImpactAnalysisRequestResponse request(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        authorizationGateway.assertCanAnalyzeChangeRequest(actorMemberId, projectId);
        UUID reviewVersionId = currentReview(projectId, changeRequestId);
        if (reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "검토 버전이 없습니다. 요청 항목을 먼저 만드세요.");
        }
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        if (review.frozenAt() != null) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "동결된 검토 버전은 산정할 수 없습니다.");
        }
        LatestAnalysisView impact = aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), IMPACT).get(reviewVersionId);
        if (impact != null && inProgress(impact.latestStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "영향 산정이 이미 진행 중입니다.");
        }

        LatestAnalysisView scope = aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), SCOPE).get(reviewVersionId);
        if (scope == null || scope.latestCompleted() == null || !COMPLETED.equals(scope.latestStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "완료된 범위 분석이 필요합니다. 범위 분석을 먼저 실행하세요.");
        }
        AiAnalysisView scopeAnalysis = scope.latestCompleted();
        JsonNode a2Input = scopeAnalysis.inputSnapshot();
        JsonNode a2Result = scopeAnalysis.result();
        requireScopeReadyForImpact(a2Result);
        requireSameItems(reviewVersionId, a2Input);

        RateCardSnapshot rateCard = projectFacade.findCurrentRateCard(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.CONFLICT, "프로젝트에 현재 단가표가 없습니다. 단가표를 먼저 등록하세요."));

        rateCard.requireKrw();
        ObjectNode input = buildInput(reviewVersionId, actorMemberId, rateCard, a2Input, a2Result);
        AiJobView job = aiAnalysisFacade.requestImpactAnalysis(reviewVersionId, actorMemberId, input);
        return new ImpactAnalysisRequestResponse(job.aiAnalysisId(), reviewVersionId, job.status());
    }

    public ImpactAnalysisStatusResponse findStatus(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        authorizationGateway.assertCanReadChangeRequest(actorMemberId, projectId);
        UUID reviewVersionId = currentReview(projectId, changeRequestId);
        List<com.weave.common.ai.dto.AiAnalysisSummary> history = reviewVersionId == null ? List.of()
                : aiAnalysisFacade.getAnalysisHistory(List.of(reviewVersionId), IMPACT);
        if (history.isEmpty()) {
            return new ImpactAnalysisStatusResponse(changeRequestId, reviewVersionId, null, null, null, null, false, null, null, null);
        }
        AiAnalysisView analysis = aiAnalysisFacade.getAnalysis(history.get(0).aiAnalysisId());
        String resultStatus = analysis.result() == null ? null : analysis.result().path("status").asText(null);
        return new ImpactAnalysisStatusResponse(changeRequestId, reviewVersionId, analysis.aiAnalysisId(),
                analysis.analysisStatus(), resultStatus, analysis.errorCode(), analysis.retryable(),
                analysis.requestedAt(), analysis.completedAt(), applicationStatus(analysis.result()));
    }

    private EstimateApplicationStatus applicationStatus(JsonNode output) {
        if (output == null) return null;
        String value = output.path("estimate_application").path("status").asText(null);
        return value == null ? null : EstimateApplicationStatus.valueOf(value);
    }

    private UUID currentReview(UUID projectId, UUID changeRequestId) {
        CurrentReviewItems current = changeRequestFacade.getCurrentReviewItems(changeRequestId);
        if (current == null || !projectId.equals(current.projectId())) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "변경 요청을 찾을 수 없습니다.");
        }
        return current.reviewVersionId();
    }

    private void requireScopeReadyForImpact(JsonNode a2Result) {
        String a2Status = a2Result.path("status").asText("");
        if (!"READY_FOR_REVIEW".equals(a2Status)) {
            throw new BusinessException(GlobalErrorCode.CONFLICT,
                    "범위 분석 결과가 산정 준비 상태가 아닙니다(상태: " + (a2Status.isBlank() ? "UNKNOWN" : a2Status) + "). 미해결 질문을 먼저 확인하세요.");
        }
        for (JsonNode q : a2Result.path("questions")) {
            if (q.path("blocking").asBoolean(false) && "open".equals(q.path("status").asText(""))) {
                throw new BusinessException(GlobalErrorCode.CONFLICT,
                        "범위 분석에 미해결 blocking 질문이 남아 있어 영향 산정을 실행할 수 없습니다.");
            }
        }
    }

    // 범위 분석 뒤 항목이 바뀌었으면(새 ID) 그 분석으로 산정하지 않는다
    private void requireSameItems(UUID reviewVersionId, JsonNode a2Input) {
        Set<String> analyzed = new HashSet<>();
        a2Input.path("items").forEach(item -> analyzed.add(item.path("item_id").asText()));
        Set<String> current = new HashSet<>();
        for (ReviewItemsResponse.Item item : changeRequestFacade.getReviewItems(reviewVersionId).items()) {
            if (item.retiredAt() == null && item.itemType() != null && "function".equals(item.itemType().toLowerCase(Locale.ROOT))) {
                current.add(item.requestItemId().toString());
            }
        }
        if (!analyzed.equals(current)) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "범위 분석 뒤 요청 항목이 바뀌었습니다. 범위 분석을 다시 실행하세요.");
        }
    }

    private ObjectNode buildInput(UUID reviewVersionId, UUID actorMemberId, RateCardSnapshot rateCard,
                                  JsonNode a2Input, JsonNode a2Result) {
        String now = OffsetDateTime.now().toString();
        ObjectNode input = objectMapper.createObjectNode();
        input.set("context", a2Result.path("context").deepCopy());
        input.put("rate_card_id", rateCard.rateCardVersionId().toString());
        // 산정 기준 시점 (요청 원문 수신 시각이 아니라 산정 요청 시각)
        input.put("received_at", now);
        input.set("items", a2Input.path("items").deepCopy());
        input.set("constraints", a2Input.path("constraints").isArray() ? a2Input.path("constraints").deepCopy() : objectMapper.createArrayNode());
        input.set("answers", a2Input.path("answers").isArray() ? a2Input.path("answers").deepCopy() : objectMapper.createArrayNode());
        input.set("a2_result", a2Result.deepCopy());
        input.set("pm_review", pmReview(reviewVersionId, actorMemberId, now, a2Result));
        return input;
    }

    // 항목마다 PM 확정 판단을 쓰고, 없으면 AI 판정을 그대로 쓴다. 범위 밖만 산정한다
    private ObjectNode pmReview(UUID reviewVersionId, UUID actorMemberId, String now, JsonNode a2Result) {
        Map<String, ConfirmedJudgmentView> judgments = new HashMap<>();
        for (ConfirmedJudgmentView judgment : scopeFacade.getConfirmedJudgments(reviewVersionId)) {
            if (judgment.scopeStatus() != null) {
                judgments.put(judgment.requestItemId().toString(), judgment);
            }
        }
        ObjectNode review = objectMapper.createObjectNode();
        review.put("review_id", "PMR-" + reviewVersionId);
        review.put("review_revision", 1);
        review.put("target_result_id", a2Result.path("meta").path("result_id").asText(null));
        review.put("reviewer", actorMemberId.toString());
        review.put("reviewed_at", now);
        review.put("status", "REVIEWED");
        ArrayNode items = review.putArray("items");
        for (JsonNode assessment : a2Result.path("assessments")) {
            String itemId = assessment.path("item_id").asText();
            String aiLabel = assessment.path("label").asText();
            ConfirmedJudgmentView judgment = judgments.get(itemId);
            String pmLabel = judgment == null ? aiLabel : judgment.scopeStatus().name().toLowerCase(Locale.ROOT);
            ObjectNode item = items.addObject();
            item.put("item_id", itemId);
            item.put("ai_label", aiLabel);
            item.put("pm_label", pmLabel);
            item.put("estimate", "out_of_scope".equals(pmLabel));
            String reason = judgment == null || judgment.judgmentReason() == null ? "" : judgment.judgmentReason();
            item.put("reason", !pmLabel.equals(aiLabel) && reason.isBlank() ? "PM 판단" : reason);
            item.putArray("evidence_refs");
        }
        return review;
    }

    private boolean inProgress(String status) {
        return status != null && !COMPLETED.equals(status) && !FAILED.equals(status);
    }
}
