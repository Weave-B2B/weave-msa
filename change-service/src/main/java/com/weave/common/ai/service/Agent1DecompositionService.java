package com.weave.common.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.DraftReviewContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changerequest.facade.ExternalMailIntakeFacade;
import com.weave.common.ai.client.Agent1Client;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.DecompositionInput;
import com.weave.common.ai.dto.DecompositionStatusResponse;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 변경 요청의 원문을 AI Agent 1로 구조화해 현재 검토 버전(ReviewVersion)에 항목으로 반영하는 서비스.
 *
 * - 비동기(requestDecomposition): 분석을 QUEUED로 저장하면 커밋 후 AI 서버로 보내지고, 결과가 오면
 *   {@link DecompositionResultHandler}가 항목을 저장한다. 진행 상태는 getDecompositionStatus로 조회한다.
 * - 동기(decomposeAndSave): 기존 화면 호환용. AI를 직접 부르고 같은 결과 처리기로 항목을 저장한다.
 *   긴 요청은 AI 응답 대기 시간 제한에 걸릴 수 있어 화면이 비동기로 바뀌면 제거한다.
 */
@Service
@lombok.extern.slf4j.Slf4j
@RequiredArgsConstructor
public class Agent1DecompositionService {

    static final String AGENT1_CALL_FAILED = "AGENT1_CALL_FAILED";
    private static final String COMPLETED = "COMPLETED";
    private static final String FAILED = "FAILED";

    private final ChangeRequestFacade changeRequestFacade;
    private final Agent1Client agent1Client;
    private final ChangeIdentityGateway commonFacade;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ObjectMapper objectMapper;
    private final ExternalMailIntakeFacade mailIntakeFacade;
    private final com.weave.mail.facade.MailReplyFacade mailReplyFacade;

    /** 비동기 항목 분해 요청. 같은 검토 버전에 진행 중인 분해가 있으면 409 */
    @Transactional
    public AiJobView requestDecomposition(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        Agent1Request request = prepare(projectId, changeRequestId, reviewVersionId, actorMemberId);
        LatestAnalysisView latest = latest(reviewVersionId);
        if (latest != null && inProgress(latest.latestStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "진행 중인 항목 분해가 있습니다. 끝난 뒤 다시 요청해 주세요.");
        }
        return aiAnalysisFacade.requestDecomposition(reviewVersionId, actorMemberId,
                new DecompositionInput(objectMapper.valueToTree(request),
                        changeRequestFacade.pinAnalysisSource(changeRequestId, request.messageText(), request.receivedAt())), true);
    }

    /** 검토 버전의 최근 항목 분해 상태. 분해한 적이 없으면 status = null */
    @Transactional(readOnly = true)
    public DecompositionStatusResponse getDecompositionStatus(UUID projectId, UUID changeRequestId, UUID reviewVersionId,
                                                              UUID actorMemberId) {
        requireMember(actorMemberId);
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        requireSameProject(projectId, changeRequestFacade.getLatestSourceContext(changeRequestId));
        if (!changeRequestId.equals(changeRequestFacade.getReviewContext(reviewVersionId).changeRequestId())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "변경 요청에 속하지 않는 검토 버전입니다.");
        }
        List<com.weave.common.ai.dto.AiAnalysisSummary> history =
                aiAnalysisFacade.getAnalysisHistory(List.of(reviewVersionId), AiAnalysisFacade.DECOMPOSITION);
        if (history.isEmpty()) {
            return new DecompositionStatusResponse(reviewVersionId, null, null, null, false, null, null);
        }
        var view = aiAnalysisFacade.getAnalysis(history.get(0).aiAnalysisId());
        return new DecompositionStatusResponse(reviewVersionId, view.aiAnalysisId(), view.analysisStatus(),
                view.errorCode(), view.retryable(), view.requestedAt(), view.completedAt());
    }

    /** 동기 항목 분해 (기존 화면 호환). AI를 직접 호출하고 결과 처리기로 항목을 저장한 뒤 검토 버전 상세를 돌려준다 */
    @Transactional
    public ReviewDetailResponse decomposeAndSave(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        Agent1Request request = prepare(projectId, changeRequestId, reviewVersionId, actorMemberId);
        var job = aiAnalysisFacade.requestDecomposition(reviewVersionId, actorMemberId,
                new DecompositionInput(objectMapper.valueToTree(request),
                        changeRequestFacade.pinAnalysisSource(changeRequestId, request.messageText(), request.receivedAt())), false);
        Agent1Response response;
        try {
            response = agent1Client.itemize(request);
        } catch (RuntimeException e) {
            aiAnalysisFacade.fail(job.aiAnalysisId(), AGENT1_CALL_FAILED, true);
            throw e;
        }
        aiAnalysisFacade.complete(job.aiAnalysisId(), objectMapper.valueToTree(response));   // DecompositionResultHandler가 항목 저장
        return changeRequestFacade.getReviewDetail(projectId, changeRequestId, reviewVersionId);
    }

    /** 권한·소속·원문을 확인하고 Agent 1 요청을 만든다 */
    private Agent1Request prepare(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        requireMember(actorMemberId);
        if (projectId == null || changeRequestId == null || reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);
        ChangeRequestSourceContext cr = changeRequestFacade.getLatestSourceContext(changeRequestId);
        requireSameProject(projectId, cr);
        DraftReviewContext review = changeRequestFacade.requireDraftReview(reviewVersionId);
        if (!cr.hasSource()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "분석할 변경 요청 원문(RequestSource)이 없습니다.");
        }
        Agent1Request request = Agent1Request.of(
                changeRequestId.toString(),
                projectId.toString(),
                cr.changeRequestTitle(),
                (int) review.itemRevision(),
                cr.originalText(),
                cr.receivedAt().toString(),
                List.of()
        );
        // 자동 수집 회신(#111): 이전 메일과 현재 항목을 맥락으로 붙여 Agent 1이 수정·철회·추가를 구분하게 한다
        return mailIntakeFacade.getThreadContext(changeRequestId, reviewVersionId)
                .map(thread -> request.withThread(
                        thread.messages().stream().map(m -> new Agent1Request.ThreadMessageDto(
                                m.messageId(), m.receivedAt().toString(), "고객", m.text())).toList(),
                        thread.items().stream().map(i -> new Agent1Request.ExistingItemDto(
                                i.requestItemId().toString(), i.itemType(), i.content())).toList()))
                .orElseGet(() -> withPreviousRequest(request, changeRequestId));
    }

    /**
     * 완료된 요청에 고객이 다시 회신해 만든 새 요청(#163): 이전 요청의 고객 메일과 우리가 보낸 마지막 회신(견적 안내)을
     * 맥락으로만 붙인다. 기존 항목은 주지 않아 수정·철회 판단이 돌지 않는다. 맥락을 못 만들면 새 메일만 분석한다
     */
    private Agent1Request withPreviousRequest(Agent1Request request, UUID changeRequestId) {
        try {
            return mailIntakeFacade.getPreviousRequestContext(changeRequestId).map(previous -> {
                List<Agent1Request.ThreadMessageDto> messages = new java.util.ArrayList<>(previous.customerMessages().stream()
                        .map(m -> new Agent1Request.ThreadMessageDto(m.messageId(),
                                m.receivedAt() == null ? "" : m.receivedAt().toString(), "고객", m.text()))
                        .toList());
                mailReplyFacade.latestSentReply(previous.changeRequestId()).ifPresent(sent -> messages.add(
                        new Agent1Request.ThreadMessageDto(sent.messageId(),
                                sent.sentAt() == null ? "" : sent.sentAt().toString(), "담당자(견적 회신)", sent.body())));
                return messages.isEmpty() ? request : request.withThread(messages, List.of());
            }).orElse(request);
        } catch (RuntimeException e) {
            log.warn("이전 요청 맥락 구성 실패, 새 메일만 분석: changeRequestId={}, {}", changeRequestId, e.getMessage());
            return request;
        }
    }

    private LatestAnalysisView latest(UUID reviewVersionId) {
        return aiAnalysisFacade.getLatestAnalyses(List.of(reviewVersionId), AiAnalysisFacade.DECOMPOSITION).get(reviewVersionId);
    }

    private static boolean inProgress(String status) {
        return status != null && !COMPLETED.equals(status) && !FAILED.equals(status);
    }

    private static void requireMember(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
    }

    private static void requireSameProject(UUID projectId, ChangeRequestSourceContext cr) {
        if (!projectId.equals(cr.projectId())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN, "프로젝트에 속하지 않는 변경 요청입니다.");
        }
    }
}
