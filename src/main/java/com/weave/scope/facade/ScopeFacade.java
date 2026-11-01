package com.weave.scope.facade;

import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.service.ScopeSummaryService;
import lombok.RequiredArgsConstructor;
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

    /**
     * 여러 CR의 범위 요약 (B CR-02 목록 화면의 "범위 판단" 표시용).
     * 결과는 CR ID 키, 입력 순서 유지. 빈 목록이면 빈 Map.
     * CR ID 중복·null은 호출 측 버그로 보고 IllegalArgumentException.
     * AI 집계·범위 분석 상태는 G 분석 조회 연동 전까지 null.
     */
    public Map<UUID, ScopeSummary> summarize(List<ScopeSummaryQuery> queries) {
        return scopeSummaryService.summarizeAll(queries);
    }
}
