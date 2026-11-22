package com.weave.common.ai.facade;

import com.weave.common.ai.service.Agent1DecompositionService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 다른 파트(mail 등)가 Agent 1 비동기 분해를 요청하는 진입점 */
@Component
@RequiredArgsConstructor
public class Agent1Facade {

    private final Agent1DecompositionService agent1DecompositionService;

    /** 비동기 항목 분해 요청. 같은 검토 버전에 진행 중인 분해가 있으면 CONFLICT */
    public UUID requestDecomposition(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        return agent1DecompositionService
                .requestDecomposition(projectId, changeRequestId, reviewVersionId, actorMemberId)
                .aiAnalysisId();
    }
}
