package com.weave.scope.facade;

import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.service.JudgmentService;
import com.weave.scope.service.ScopeAnalysisService;
import com.weave.scope.service.ScopeSummaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * C파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 scope의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.scope.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class ScopeFacade {

    private final ScopeSummaryService scopeSummaryService;
    private final JudgmentService judgmentService;
    private final ObjectProvider<ScopeAnalysisService> scopeAnalysisServiceProvider;
    private final com.weave.scope.service.DocumentJudgmentRefService documentJudgmentRefService;

    public ScopeAnalysisResponse findScopeAnalysis(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        return scopeAnalysisServiceProvider.getObject().findResult(projectId, changeRequestId, null, actorMemberId);
    }

    /**
     * 여러 CR의 범위 요약 (B CR-02 목록 화면의 "범위 판단" 표시용).
     * 결과는 CR ID 키, 입력 순서 유지. 빈 목록이면 빈 Map.
     * CR ID 중복·null은 호출 측 버그로 보고 IllegalArgumentException.
     * AI 집계·범위 분석 상태는 G 분석 조회 연동 전까지 null.
     */
    public Map<UUID, ScopeSummary> summarize(List<ScopeSummaryQuery> queries) {
        return scopeSummaryService.summarizeAll(queries);
    }

    /**
     * 검토 버전의 요청 항목별 현재 범위 판단 (E 협의안 작성용: 포함 항목 결정, UNCLEAR 항목 협의 차단).
     * 항목마다 가장 최근 판단 1건, B 항목 순서 유지. 판단이 없는 항목도 포함하고 판단 값은 null.
     * reviewVersionId null은 IllegalArgumentException, 없는 검토 버전은 B의 BusinessException(NOT_FOUND).
     * approvedChangeRef는 G 분석 조회 연동 전까지 null.
     */
    public List<ConfirmedJudgmentView> getConfirmedJudgments(UUID reviewVersionId) {
        return judgmentService.getConfirmedJudgments(reviewVersionId);
    }

    /**
     * 문서 버전들의 청크를 AI 근거로 쓴 기존 변경 요청 판정 (#127 문서 검토·관련 AI 판단 화면).
     * 제외된 근거·은퇴한 항목은 빼고, 같은 항목이 여러 청크를 근거로 쓰면 청크마다 한 줄이다.
     */
    public java.util.List<com.weave.scope.dto.DocumentJudgmentRef> getAiJudgmentRefs(UUID projectId,
                                                                                       java.util.Collection<UUID> documentChunkIds) {
        return documentJudgmentRefService.find(projectId, documentChunkIds);
    }
}
