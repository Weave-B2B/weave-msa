package com.weave.scope.service;

import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.scope.analysis.ScopeAnalysisResult;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.repository.PmJudgmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * C-11: CR 범위 요약 조회, 다른 파트용 여러 CR 범위 요약 (ScopeFacade.summarize)
 *
 * C-11은 G 권한·B CR(현재 검토 버전·요청 항목 목록)을 확인한다.
 * AI 집계는 검토 버전의 가장 최근 완료 범위 분석(G) 결과로 한다. 재분석 중이어도 직전 완료 결과로 센다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScopeSummaryService {

    private final PmJudgmentRepository pmJudgmentRepository;
    private final ScopeAccessChecker scopeAccessChecker;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ScopeAnalysisResultReader resultReader;

    public ScopeSummaryResponse summarize(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        // 권한 → CR 소속(다른 프로젝트·없는 CR 404). 검토 전 CR은 검토 버전 null, 항목 0건
        CurrentReviewItems current = scopeAccessChecker.requireChangeRequest(actorMemberId, projectId, changeRequestId);
        UUID reviewVersionId = current.reviewVersionId();
        List<UUID> requestItemIds = current.requestItemIds();

        Map<UUID, ScopeStatus> latestStatus = findLatestStatus(requestItemIds);
        LatestAnalysisView latest = reviewVersionId == null
                ? null
                : findLatestAnalyses(List.of(reviewVersionId)).get(reviewVersionId);

        return new ScopeSummaryResponse(
                changeRequestId,
                reviewVersionId,
                requestItemIds.size(),
                countPm(requestItemIds, latestStatus),
                countAi(latest, readLabels(latest), requestItemIds, latestStatus)
        );
    }

    // 여러 CR 범위 요약 (B CR 목록 화면용). 항목 ID는 B가 넘긴 값을 그대로 쓰고, 판단은 모든 CR의 항목을 한 번에 조회한다
    public Map<UUID, ScopeSummary> summarizeAll(List<ScopeSummaryQuery> queries) {
        // 입력 오류는 호출 측(다른 파트 코드) 버그라 API 오류 코드가 아니라 IllegalArgumentException으로 막는다
        if (queries == null) {
            throw new IllegalArgumentException("queries가 null입니다");
        }
        Set<UUID> changeRequestIds = new HashSet<>();
        Set<UUID> allItemIds = new HashSet<>();
        for (ScopeSummaryQuery query : queries) {
            if (query == null || query.changeRequestId() == null || query.requestItemIds() == null) {
                throw new IllegalArgumentException("CR ID와 요청 항목 ID 목록은 null일 수 없습니다");
            }
            if (!changeRequestIds.add(query.changeRequestId())) {
                throw new IllegalArgumentException("같은 CR ID가 중복되었습니다: " + query.changeRequestId());
            }
            allItemIds.addAll(query.requestItemIds());
        }

        Map<UUID, ScopeStatus> latestStatus = findLatestStatus(allItemIds);

        // 검토 버전별 최근 분석도 모든 CR을 한 번에 조회한다
        Map<UUID, LatestAnalysisView> latestAnalyses = findLatestAnalyses(queries.stream()
                .map(ScopeSummaryQuery::reviewVersionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());

        Map<UUID, ScopeSummary> summaries = new LinkedHashMap<>();
        for (ScopeSummaryQuery query : queries) {
            LatestAnalysisView latest = query.reviewVersionId() == null ? null : latestAnalyses.get(query.reviewVersionId());
            Map<UUID, AiScopeLabel> labels = readLabels(latest);
            summaries.put(query.changeRequestId(), new ScopeSummary(
                    query.changeRequestId(),
                    query.reviewVersionId(),
                    query.requestItemIds().size(),
                    countPm(query.requestItemIds(), latestStatus),
                    countAi(latest, labels, query.requestItemIds(), latestStatus),
                    latest == null ? null : latest.latestStatus(),
                    query.requestItemIds().stream()
                            .map(itemId -> new ScopeSummary.ItemStatus(itemId, latestStatus.get(itemId), labels.get(itemId)))
                            .toList()
            ));
        }
        return summaries;
    }

    // 요청 항목 ID 목록 → PM 집계. C-11과 다른 파트용 요약(summarizeAll)이 함께 쓴다
    public ScopeSummaryResponse.PmSummary summarizePm(List<UUID> requestItemIds) {
        return countPm(requestItemIds, findLatestStatus(requestItemIds));
    }

    // 항목 ID → 가장 최근 판단 값. 판단이 없는 항목은 없다
    private Map<UUID, ScopeStatus> findLatestStatus(Collection<UUID> requestItemIds) {
        if (requestItemIds.isEmpty()) {
            return Map.of();
        }
        return pmJudgmentRepository.findLatestByRequestItemIds(requestItemIds).stream()
                .collect(Collectors.toMap(PmJudgment::getRequestItemId, PmJudgment::getScopeStatus));
    }

    private ScopeSummaryResponse.PmSummary countPm(List<UUID> requestItemIds, Map<UUID, ScopeStatus> latestStatus) {
        Map<ScopeStatus, Long> countByStatus = requestItemIds.stream()
                .map(latestStatus::get)
                .filter(status -> status != null)
                .collect(Collectors.groupingBy(status -> status, Collectors.counting()));

        int inScope = count(countByStatus, ScopeStatus.IN_SCOPE);
        int outOfScope = count(countByStatus, ScopeStatus.OUT_OF_SCOPE);
        int unclear = count(countByStatus, ScopeStatus.UNCLEAR);
        int judgedItems = inScope + outOfScope + unclear;

        return new ScopeSummaryResponse.PmSummary(
                judgedItems,
                inScope,
                outOfScope,
                unclear,
                requestItemIds.size() - judgedItems
        );
    }

    // 분석한 적 없는 검토 버전은 결과에 없다 (G). 검토 버전이 없으면 G를 부르지 않는다
    private Map<UUID, LatestAnalysisView> findLatestAnalyses(List<UUID> reviewVersionIds) {
        if (reviewVersionIds.isEmpty()) {
            return Map.of();
        }
        return aiAnalysisFacade.getLatestAnalyses(reviewVersionIds, ScopeAnalysisService.ANALYSIS_TYPE);
    }

    /**
     * 가장 최근 완료 분석의 라벨별 건수. 완료된 분석이 없으면 null
     * 집계 대상은 지금 검토 버전의 항목만 (분석 후 추가된 항목은 notAnalyzed)
     * mismatched는 PM 판단과 AI 라벨이 둘 다 있는 항목 중 다른 것. APPROVED_CHANGE는 IN_SCOPE로 비교한다
     */
    private ScopeSummaryResponse.AiSummary countAi(LatestAnalysisView latest, Map<UUID, AiScopeLabel> labels,
                                                   List<UUID> requestItemIds, Map<UUID, ScopeStatus> latestStatus) {
        AiAnalysisView completed = latest == null ? null : latest.latestCompleted();
        if (completed == null) {
            return null;
        }

        Map<AiScopeLabel, Integer> countByLabel = new EnumMap<>(AiScopeLabel.class);
        int notAnalyzed = 0;
        int mismatched = 0;
        for (UUID itemId : requestItemIds) {
            AiScopeLabel label = labels.get(itemId);
            if (label == null) {
                notAnalyzed++;
                continue;
            }
            countByLabel.merge(label, 1, Integer::sum);
            ScopeStatus pm = latestStatus.get(itemId);
            if (pm != null && pm != label.toScopeStatus()) {
                mismatched++;
            }
        }
        return new ScopeSummaryResponse.AiSummary(
                completed.aiAnalysisId(),
                completed.completedAt(),
                countByLabel.getOrDefault(AiScopeLabel.IN_SCOPE, 0),
                countByLabel.getOrDefault(AiScopeLabel.OUT_OF_SCOPE, 0),
                countByLabel.getOrDefault(AiScopeLabel.UNCLEAR, 0),
                countByLabel.getOrDefault(AiScopeLabel.APPROVED_CHANGE, 0),
                notAnalyzed,
                mismatched
        );
    }

    // 가장 최근 완료 분석의 항목별 AI 라벨. 완료된 분석이 없으면 빈 Map
    private Map<UUID, AiScopeLabel> readLabels(LatestAnalysisView latest) {
        AiAnalysisView completed = latest == null ? null : latest.latestCompleted();
        if (completed == null) {
            return Map.of();
        }
        return resultReader.read(completed.result()).assessments().stream()
                .collect(Collectors.toMap(ScopeAnalysisResult.Assessment::requestItemId, ScopeAnalysisResult.Assessment::label));
    }

    private int count(Map<ScopeStatus, Long> countByStatus, ScopeStatus status) {
        return countByStatus.getOrDefault(status, 0L).intValue();
    }
}
