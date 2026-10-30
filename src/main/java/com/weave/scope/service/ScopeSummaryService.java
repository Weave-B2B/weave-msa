package com.weave.scope.service;

import com.weave.scope.dto.ScopeSummaryResponse;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.entity.enums.ScopeStatus;
import com.weave.scope.repository.PmJudgmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * C-11: CR 범위 요약 조회
 *
 * G의 프로젝트 접근 권한·AI 분석 결과, B의 CR·현재 검토 버전·요청 항목 목록은 Facade 연동 후 추가한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScopeSummaryService {

    private final PmJudgmentRepository pmJudgmentRepository;

    public ScopeSummaryResponse summarize(UUID projectId, UUID changeRequestId) {
        // TODO(G): 경로 프로젝트 접근 권한 확인
        // TODO(B): CR 존재·경로 프로젝트 소속 확인 (아니면 404), 현재 검토 버전 ID와 그 버전의 요청 항목 ID 목록 조회
        //          B 연동 전에는 집계 대상 항목을 알 수 없어 검토 버전 null, 항목 0건으로 응답한다
        //          집계(summarizePm)는 테스트 코드로 검증함. 연결 후 통합 테스트·Postman으로 API 전체 확인
        UUID reviewVersionId = null;
        List<UUID> requestItemIds = List.of();

        // TODO(G): 검토 버전의 가장 최근 완료 분석 결과(assessments[].label)로 AI 집계. 없으면 null
        ScopeSummaryResponse.AiSummary ai = null;

        return new ScopeSummaryResponse(
                changeRequestId,
                reviewVersionId,
                requestItemIds.size(),
                summarizePm(requestItemIds),
                ai
        );
    }

    // 요청 항목 ID 목록 → PM 집계. B 연동 후 C-11과 다른 파트용 요약(ScopeFacade)이 함께 쓴다
    public ScopeSummaryResponse.PmSummary summarizePm(List<UUID> requestItemIds) {
        if (requestItemIds.isEmpty()) {
            return new ScopeSummaryResponse.PmSummary(0, 0, 0, 0, 0);
        }

        Map<ScopeStatus, Long> countByStatus = pmJudgmentRepository.findLatestByRequestItemIds(requestItemIds).stream()
                .collect(Collectors.groupingBy(PmJudgment::getScopeStatus, Collectors.counting()));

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

    private int count(Map<ScopeStatus, Long> countByStatus, ScopeStatus status) {
        return countByStatus.getOrDefault(status, 0L).intValue();
    }
}
