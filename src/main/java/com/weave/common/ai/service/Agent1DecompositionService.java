package com.weave.common.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.client.Agent1Client;
import com.weave.common.ai.dto.DecompositionInput;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.dto.ChangeRequestAction;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 변경 요청의 원문을 읽어 AI Agent 1을 호출하고,
 * 구조화된 항목(items)을 현재 검토 버전(ReviewVersion)에 저장/반영하는 서비스.
 */
@Service
@RequiredArgsConstructor
public class Agent1DecompositionService {

    private static final Logger log = LoggerFactory.getLogger(Agent1DecompositionService.class);

    private final ChangeRequestFacade changeRequestFacade;
    private final Agent1Client agent1Client;
    private final CommonFacade commonFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ObjectMapper objectMapper;

    /**
     * Agent 1 분해 실행 및 결과 저장.
     */
    @Transactional
    public ReviewDetailResponse decomposeAndSave(
            UUID projectId,
            UUID changeRequestId,
            UUID reviewVersionId,
            UUID actorMemberId
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null || reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);

        ChangeRequestSourceContext cr = changeRequestFacade.getLatestSourceContext(changeRequestId);

        if (!projectId.equals(cr.projectId())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "프로젝트에 속하지 않는 변경 요청입니다.");
        }

        DraftReviewContext review = changeRequestFacade.requireDraftReview(reviewVersionId);

        if (!cr.hasSource()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "분석할 변경 요청 원문(RequestSource)이 없습니다.");
        }
        String originalText = cr.originalText();

        // 1. Agent 1 요청 빌드
        Agent1Request agent1Request = Agent1Request.of(
                changeRequestId.toString(),
                projectId.toString(),
                cr.changeRequestTitle(),
                (int) review.itemRevision(),
                originalText,
                cr.receivedAt().toString(),
                List.of()
        );

        // 2. AI 분석 이력(AiAnalysis) 생성 (QUEUED)
        var job = aiAnalysisFacade.requestDecomposition(
                reviewVersionId,
                actorMemberId,
                new DecompositionInput(objectMapper.valueToTree(agent1Request))
        );

        // 3. AI Server Agent 1 호출
        Agent1Response agent1Response;
        try {
            agent1Response = agent1Client.itemize(agent1Request);
            aiAnalysisFacade.complete(job.aiAnalysisId(), objectMapper.valueToTree(agent1Response));
        } catch (Exception e) {
            aiAnalysisFacade.fail(job.aiAnalysisId(), "AGENT1_CALL_FAILED", true);
            throw e;
        }

        // 4. 응답 Items -> SaveRequestItemsRequest.Item 변환
        List<SaveRequestItemsRequest.Item> saveItems = new ArrayList<>();
        int originalTextLength = originalText.codePointCount(0, originalText.length());

        if (agent1Response.items() != null) {
            for (Agent1Response.ItemDto item : agent1Response.items()) {
                String itemType = (item.itemType() == null || item.itemType().isBlank())
                        ? "function"
                        : item.itemType().trim().toLowerCase();
                String content = item.text() != null ? item.text().trim() : "";
                if (content.isBlank()) {
                    continue;
                }

                Integer start = null;
                Integer end = null;
                if (item.spans() != null && !item.spans().isEmpty()) {
                    Agent1Response.SpanDto span = item.spans().get(0);
                    if (span.start() >= 0 && span.end() > span.start() && span.end() <= originalTextLength) {
                        start = span.start();
                        end = span.end();
                    }
                }

                saveItems.add(new SaveRequestItemsRequest.Item(
                        null,
                        itemType,
                        content,
                        cr.requestSourceId(),
                        start,
                        end,
                        List.of(),
                        "function".equals(itemType) ? item.changeKind() : null
                ));
            }
        }

        // 5. 항목 전체 저장 (B파트 facade → RequestItemService.save)
        SaveRequestItemsRequest saveRequest = new SaveRequestItemsRequest(
                review.itemRevision(),
                "AI Agent 1 요청 구조화 자동 반영",
                saveItems
        );

        log.info("Agent 1 분석 결과 반영 완료: changeRequestId={}, reviewVersionId={}, itemsSaved={}",
                changeRequestId, reviewVersionId, saveItems.size());

        return changeRequestFacade.saveRequestItems(projectId, changeRequestId, reviewVersionId, actorMemberId, saveRequest);
    }
}
