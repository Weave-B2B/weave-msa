package com.weave.common.ai.service;

import com.weave.changerequest.dto.SourceAnalysisReference;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.dto.ThreadItemChange;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.dto.DecompositionCompletedEvent;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiResultHandler;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 항목 분해(Agent 1) 결과 처리기 (analysisType = DECOMPOSITION).
 *
 * G가 결과를 받으면(complete) 결과 저장 전에 이 처리기를 부른다. G의 트랜잭션에 함께 묶여서,
 * 항목 저장이 실패하면 분석 결과 저장도 취소된다. 동기 API와 비동기(AI 서버 → complete) 경로가 같은 저장 로직을 쓴다.
 * 같은 결과가 다시 와도 G가 COMPLETED면 부르지 않으므로 항목을 두 번 저장하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DecompositionResultHandler implements AiResultHandler {

    static final String ERROR_STATUS = "ERROR";
    static final String DEFAULT_ITEM_TYPE = "function";

    private final ChangeRequestFacade changeRequestFacade;
    // G 분석 서비스가 결과 처리기 목록을 주입받으므로, G Facade를 바로 주입하면 순환 참조가 된다 → 쓸 때 꺼낸다
    private final ObjectProvider<AiAnalysisFacade> aiAnalysisFacade;
    private final ObjectMapper objectMapper;
    private final ExternalMailIntakeFacade mailIntakeFacade;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public String analysisType() {
        return AiAnalysisFacade.DECOMPOSITION;
    }

    @Override
    @Transactional
    public void onCompleted(UUID aiAnalysisId, UUID reviewVersionId, JsonNode output) {
        Agent1Response response = read(output);
        if (ERROR_STATUS.equals(response.status())) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "AI가 오류 상태(ERROR)로 항목 분해 결과를 보냈습니다.");
        }
        ReviewContext review = changeRequestFacade.getReviewContext(reviewVersionId);
        DraftReviewContext draft = changeRequestFacade.requireDraftReview(reviewVersionId);
        var analysis = aiAnalysisFacade.getObject().getAnalysis(aiAnalysisId);
        var snapshot = analysis.inputSnapshot();
        if (snapshot == null || !snapshot.isObject()) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "분석 시작 원문이 없습니다. 다시 분석해 주세요.");
        }
        var reference = snapshot.hasNonNull("source_ref")
                ? objectMapper.convertValue(snapshot.get("source_ref"), SourceAnalysisReference.class)
                : changeRequestFacade.pinAnalysisSource(review.changeRequestId(),
                        snapshot.path("message_text").asText(null), snapshot.path("received_at").asText(null));
        ChangeRequestSourceContext source = changeRequestFacade.getAnalysisSource(review.changeRequestId(), reference);
        UUID requestedBy = analysis.requestedBy();

        List<SaveRequestItemsRequest.Item> items = toItems(response, source);
        if (mailIntakeFacade.isExternalReply(review.changeRequestId())) {
            if (hasThreadActions(response)) {
                // 자동 수집 회신(#111): 맥락을 본 Agent 1이 정한 추가·수정·철회를 반영한다
                mailIntakeFacade.applyThreadItems(review.projectId(), review.changeRequestId(), reviewVersionId,
                        requestedBy, draft.itemRevision(), source.requestSourceId(),
                        "AI Agent 1 회신 구조화 자동 반영", toChanges(response, source));
            } else {
                // action이 없는 응답(맥락 미지원 AI 서버): 이전 원문의 항목은 유지하고 최신 원문 항목만 덧붙인다
                mailIntakeFacade.appendRequestItems(review.projectId(), review.changeRequestId(), reviewVersionId,
                        requestedBy, draft.itemRevision(), source.requestSourceId(),
                        "AI Agent 1 회신 구조화 자동 추가", items);
            }
        } else {
            changeRequestFacade.saveRequestItems(review.projectId(), review.changeRequestId(), reviewVersionId,
                    requestedBy, new SaveRequestItemsRequest(draft.itemRevision(), "AI Agent 1 요청 구조화 자동 반영", items));
        }
        changeRequestFacade.updateSourceAnalysis(review.changeRequestId(), reference, response.summary(), response.title());
        // 범위 판정 대상 수 (#127): 기능 확인·변경·결함 항목
        // PM 회신 항목 수 (#147): 진행 현황·일정 조율 등. 견적·알림만 있는 메일은 자동 분석하지 않는다
        var savedItems = changeRequestFacade.getReviewItems(reviewVersionId).items();
        int functionCount = (int) savedItems.stream().filter(ReviewItemsResponse.Item::scopeTarget).count();
        int replyCount = (int) savedItems.stream().filter(ReviewItemsResponse.Item::needsReply).count();
        eventPublisher.publishEvent(new DecompositionCompletedEvent(review.projectId(), review.changeRequestId(),
                reviewVersionId, requestedBy, functionCount, replyCount));
        log.info("Agent 1 분석 결과 반영 완료: aiAnalysisId={}, reviewVersionId={}, itemsSaved={}",
                aiAnalysisId, reviewVersionId, items.size());
    }

    @Override
    public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        log.warn("Agent 1 항목 분해 실패: aiAnalysisId={}, errorCode={}, retryable={}", aiAnalysisId, errorCode, retryable);
    }

    private Agent1Response read(JsonNode output) {
        try {
            return objectMapper.treeToValue(output, Agent1Response.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "항목 분해 결과 형식이 올바르지 않습니다.");
        }
    }

    static boolean hasThreadActions(Agent1Response response) {
        return response.items() != null && response.items().stream().anyMatch(i -> i.action() != null);
    }

    /** 회신 분석 결과 → 추가·수정·철회 목록. 대상 ID가 UUID가 아니면 추가로 본다 */
    static List<ThreadItemChange> toChanges(Agent1Response response, ChangeRequestSourceContext source) {
        List<ThreadItemChange> changes = new ArrayList<>();
        for (Agent1Response.ItemDto dto : response.items()) {
            SaveRequestItemsRequest.Item item = toItem(dto, source);
            if (item == null) {
                continue;
            }
            ThreadItemChange.Action action = switch (dto.action() == null ? "new" : dto.action().toLowerCase()) {
                case "update" -> ThreadItemChange.Action.UPDATE;
                case "retract" -> ThreadItemChange.Action.RETRACT;
                default -> ThreadItemChange.Action.NEW;
            };
            UUID target = parseUuid(dto.targetItemId());
            changes.add(new ThreadItemChange(target == null ? ThreadItemChange.Action.NEW : action, target, item));
        }
        return changes;
    }

    private static UUID parseUuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** AI 항목 → 저장 항목. 원문 위치는 원문 범위 안일 때만 넣는다 */
    public static List<SaveRequestItemsRequest.Item> toItems(Agent1Response response, ChangeRequestSourceContext source) {
        List<SaveRequestItemsRequest.Item> items = new ArrayList<>();
        if (response.items() == null) {
            return items;
        }
        for (Agent1Response.ItemDto item : response.items()) {
            SaveRequestItemsRequest.Item converted = toItem(item, source);
            if (converted != null) {
                items.add(converted);
            }
        }
        return items;
    }

    /** 항목 1개 변환. 내용이 비면 null */
    private static SaveRequestItemsRequest.Item toItem(Agent1Response.ItemDto item, ChangeRequestSourceContext source) {
        String originalText = source.originalText() == null ? "" : source.originalText();
        int originalTextLength = originalText.codePointCount(0, originalText.length());
        String itemType = (item.itemType() == null || item.itemType().isBlank())
                ? DEFAULT_ITEM_TYPE
                : item.itemType().trim().toLowerCase();
        String content = item.text() != null ? item.text().trim() : "";
        if (content.isBlank()) {
            return null;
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
        return new SaveRequestItemsRequest.Item(
                null,
                itemType,
                content,
                source.requestSourceId(),
                start,
                end,
                List.of(),
                DEFAULT_ITEM_TYPE.equals(itemType) ? item.changeKind() : null,
                blankToNull(item.intent())
        );
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase();
    }
}
