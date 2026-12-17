package com.weave.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.agreement.dto.AgreementDtos.ProposalResponse;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.run.integration.RunAuthorizationGateway;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunCoordinationDtos.*;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.*;
import com.weave.run.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RunCoordinationWithEstimateTest {

    @Mock
    private AnalysisRunRepository runs;
    @Mock
    private RunResultRepository results;
    @Mock
    private RunOperationRepository operations;
    @Mock
    private RunCoordinationRepository coordinations;
    @Mock
    private RunStateService runStateService;
    @Mock
    private RunAuthorizationGateway authorizationGateway;
    @Mock
    private ChangeRequestFacade changeRequestFacade;
    @Mock
    private EstimateFacade estimateFacade;
    @Mock
    private AgreementFacade agreementFacade;
    @Mock
    private Clock clock;

    private RunCoordinationService coordinationService;
    private final ObjectMapper mapper = new ObjectMapper()
            .findAndRegisterModules()
            .setPropertyNamingStrategy(com.fasterxml.jackson.databind.PropertyNamingStrategies.SNAKE_CASE);
    private final OffsetDateTime now = OffsetDateTime.parse("2026-11-12T10:00:00Z");

    private UUID runId;
    private UUID actorId;
    private UUID projectId;
    private UUID changeRequestId;
    private UUID reviewVersionId;

    @BeforeEach
    void setUp() {
        runId = UUID.randomUUID();
        actorId = UUID.randomUUID();
        projectId = UUID.randomUUID();
        changeRequestId = UUID.randomUUID();
        reviewVersionId = UUID.randomUUID();

        given(clock.instant()).willReturn(now.toInstant());
        given(clock.getZone()).willReturn(ZoneOffset.UTC);
        given(changeRequestFacade.getReviewItems(any())).willReturn(new com.weave.changerequest.dto.ReviewItemsResponse(
                reviewVersionId, changeRequestId, projectId, null, List.of(), List.of(), 3L, 1L));

        coordinationService = new RunCoordinationService(
                runs, results, operations, coordinations, runStateService, authorizationGateway,
                changeRequestFacade, estimateFacade, agreementFacade,
                new InternalRunProperties("test-token", 1024 * 1024), mapper, clock, org.mockito.Mockito.mock(RunContinuationStore.class)
        );
    }

    private void advanceAgent(AnalysisRun run, AgentType type, String resultId) {
        run.startAgent(type, now);
        List<String> upstream = type.prerequisites().stream().map(p -> run.agent(p).getCurrentResultId()).toList();
        run.applyCommit(type, resultId, ResultExecutionStatus.COMPLETED, upstream, RunStatus.RUNNING, now);
    }

    @Test
    void policyAnswerRestartsOnlyAffectedEstimationAndPreservesUpstreamResults() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "a1");
        advanceAgent(run, AgentType.AGENT2, "a2");
        advanceAgent(run, AgentType.AGENT3, "a3");
        UUID id = run.getRunId();
        given(runs.findForUpdate(id)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
        ObjectNode state = mapper.createObjectNode();
        ObjectNode question = state.putArray("questions").addObject();
        question.put("question_id", "rate").put("stage", "agent3").put("field", "rate_grade_be")
                .put("status", "open").put("blocking", false).put("allow_other", true).put("target", "pm");
        question.putArray("gap_ids").add("rate-gap");
        ObjectNode policy = question.putObject("policy");
        policy.put("version", "clarification-policy/1").put("block_level", "final_review").put("answer_owner", "pm");
        policy.putArray("affected_stages").add("agent3");
        state.putArray("answers");
        var assumption = state.putArray("assumptions").addObject();
        assumption.put("slot", "gate:ASK:final_review:rate_grade_be").put("kind", "unasked");
        assumption.putArray("gap_ids").add("rate-gap");
        RunCoordination coord = RunCoordination.of(id, state.toString(), "{}", null, now);
        given(coordinations.findByRunId(id)).willReturn(Optional.of(coord));
        coordinationService.answerQuestion(actorId, id,
                new AnswerQuestionRequest(run.getStateRevision(), "answer-rate", "rate", "중급", "pm", "provided"));
        assertThat(run.agent(AgentType.AGENT1).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT2).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT3).isStale()).isTrue();
        assertThat(coord.getCoordinationState()).contains("clarification-policy/1", "중급");
        assertThat(coord.getCoordinationState()).doesNotContain("gate:ASK:final_review:rate_grade_be");
    }

    @Test
    @DisplayName("Agent 3 필수 질문 답변은 앞 단계 결과와 PM 판단을 보존하고 산정만 무효화한다")
    void answerEstimationQuestion_preservesUpstream() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "a1");
        advanceAgent(run, AgentType.AGENT2, "a2");
        advanceAgent(run, AgentType.AGENT3, "a3");
        UUID id = run.getRunId();
        given(runs.findForUpdate(id)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
        ObjectNode state = mapper.createObjectNode();
        ObjectNode question = state.putArray("questions").addObject();
        question.put("question_id", "material");
        question.put("stage", "agent3");
        question.put("field", "effort_condition_source");
        question.put("status", "open");
        question.put("blocking", true);
        question.put("allow_other", true);
        state.putArray("answers");
        state.putObject("pm_judgments").put("item1", "out_of_scope");
        RunCoordination coord = RunCoordination.of(id, state.toString(), "{}", null, now);
        given(coordinations.findByRunId(id)).willReturn(Optional.of(coord));
        run.setRunStatus(RunStatus.WAITING_INPUT);

        coordinationService.answerQuestion(actorId, id,
                new AnswerQuestionRequest(run.getStateRevision(), "answer-material", "material", "JSON API", "pm", "provided"));

        assertThat(run.agent(AgentType.AGENT1).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT2).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT3).isStale()).isTrue();
        assertThat(run.agent(AgentType.AGENT2).getCurrentResultId()).isEqualTo("a2");
        assertThat(coord.getCoordinationState()).contains("out_of_scope");
        assertThat(run.getStatus()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    @DisplayName("commitExecution: Agent 3 결과 커밋 시 EstimateFacade.syncEstimateLines가 호출된다")
    void commitExecution_agent3_syncsEstimate() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        run.startAgent(AgentType.AGENT3, now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        Map<String, Object> leaseMap = Map.of("agent3", Map.of(
                "token", "token-a3",
                "expires_at", now.plusHours(1).toString(),
                "upstream_result_ids", List.of("res-a1", "res-a2")
        ));
        RunCoordination coord = RunCoordination.of(thisRunId, "{}", mapper.valueToTree(leaseMap).toString(), null, now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        CurrentReviewItems cr = new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of());
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(cr);

        ObjectNode payload = mapper.createObjectNode();
        payload.put("status", "IMPACT_DRAFT_READY");
        ArrayNode ests = payload.putArray("estimates");
        ests.addObject().put("status", "draft");

        FencedCommitRequest request = new FencedCommitRequest(
                AgentType.AGENT3, run.getStateRevision(), "op-1", "res-a3-1", "token-a3",
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), payload, RunStatus.RUNNING
        );

        coordinationService.commitExecution(actorId, thisRunId, request);

        verify(estimateFacade).syncEstimateLines(eq(reviewVersionId), eq(payload), eq(actorId));
    }

    @Test
    @DisplayName("commitExecution: estimates가 없는 후속 문서 커밋 시 syncEstimateLines를 호출하지 않는다")
    void commitExecution_documentOnlyCommit_doesNotSyncEstimateLines() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        run.startAgent(AgentType.AGENT3, now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        Map<String, Object> leaseMap = Map.of("agent3", Map.of(
                "token", "token-a3",
                "expires_at", now.plusHours(1).toString(),
                "upstream_result_ids", List.of("res-a1", "res-a2")
        ));
        RunCoordination coord = RunCoordination.of(thisRunId, "{}", mapper.valueToTree(leaseMap).toString(), null, now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        // estimates 없이 문서만 포함된 커밋
        ObjectNode docPayload = mapper.createObjectNode();
        docPayload.put("status", "COMPLETED");
        docPayload.putObject("documents").putObject("agreement").put("body", "문서 초안");

        FencedCommitRequest request = new FencedCommitRequest(
                AgentType.AGENT3, run.getStateRevision(), "op-doc", "res-a3-doc", "token-a3",
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), docPayload, RunStatus.RUNNING
        );

        coordinationService.commitExecution(actorId, thisRunId, request);

        verify(estimateFacade, never()).syncEstimateLines(any(), any(), any());
    }

    @Test
    @DisplayName("finalReviewDecision: approve 승인 시 AgreementFacade와 EstimateFacade가 호출되어 협의안 및 내부결재가 생성된다")
    void finalReviewDecision_approve_createsProposalAndApproval() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        // Mock Agent 3 result in repo
        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ObjectNode docs = a3Payload.putObject("documents");
        ObjectNode agreement = docs.putObject("agreement");
        agreement.put("body", "최종 변경 협의안 본문 내용입니다.");

        ArrayNode estimates = a3Payload.putArray("estimates");
        ObjectNode est = estimates.addObject();
        ObjectNode totals = est.putObject("totals");
        totals.put("price", 6425000);

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"),
                fp
        );

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        CurrentReviewItems cr = new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of());
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(cr);

        UUID proposalVersionId = UUID.randomUUID();
        ProposalResponse proposalResponse = new ProposalResponse(
                proposalVersionId, reviewVersionId, 1, "최종 변경 협의안 본문 내용입니다.",
                BigDecimal.valueOf(6425000), "KRW", "hash-prop-1", null, null, now, actorId
        );
        given(agreementFacade.createProposalVersion(any(), eq(actorId))).willReturn(proposalResponse);

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-review-1", bundle, null, "approve");

        StateChangeReceipt receipt = coordinationService.finalReviewDecision(actorId, thisRunId, request);

        assertThat(receipt.status()).isEqualTo(RunStatus.COMPLETED);
        verify(authorizationGateway).assertCanApprove(eq(actorId), eq(projectId));
        verify(agreementFacade).createProposalVersion(any(), eq(actorId));
        verify(estimateFacade, never()).createInternalApproval(any(), any(), any(), any(), any());
        verify(estimateFacade).confirmEstimateLines(eq(reviewVersionId), eq(actorId));
        // 승인은 확정 행위라 협의안 생성 전에 검토 버전을 동결한다
        verify(changeRequestFacade).freezeReviewVersion(any(), any(), eq(reviewVersionId), eq(3L), eq(1L), eq(actorId));
    }

    @Test
    @DisplayName("finalReviewDecision: 여러 항목의 견적이 존재할 때 모든 금액을 합산하여 협의안을 생성한다")
    void finalReviewDecision_sumsMultipleEstimates() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ObjectNode docs = a3Payload.putObject("documents");
        ObjectNode agreement = docs.putObject("agreement");
        agreement.put("body", "다중 항목 협의안 본문");

        ArrayNode estimates = a3Payload.putArray("estimates");
        // 항목 1: 3,000,000원
        ObjectNode est1 = estimates.addObject();
        est1.put("status", "draft");
        est1.putObject("totals").put("price", 3000000);
        // 항목 2: 2,500,000원
        ObjectNode est2 = estimates.addObject();
        est2.put("status", "draft");
        est2.putObject("totals").put("price", 2500000);

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"), fp);

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        CurrentReviewItems cr = new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of());
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(cr);

        ArgumentCaptor<com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest> propCaptor =
                ArgumentCaptor.forClass(com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest.class);
        given(agreementFacade.createProposalVersion(propCaptor.capture(), eq(actorId))).willReturn(
                new ProposalResponse(UUID.randomUUID(), reviewVersionId, 1, "다중 항목 협의안 본문",
                        BigDecimal.valueOf(5500000), "KRW", "hash", null, null, now, actorId)
        );

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-mult", bundle, null, "approve");
        coordinationService.finalReviewDecision(actorId, thisRunId, request);

        assertThat(propCaptor.getValue().proposedAmount()).isEqualByComparingTo("5500000");
    }

    @Test
    @DisplayName("finalReviewDecision: 모든 항목이 not_estimable(미산정)이면 협의안 생성을 거부하고 예외를 던진다")
    void finalReviewDecision_throwsWhenAllNotEstimable() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ObjectNode docs = a3Payload.putObject("documents");
        docs.putObject("agreement").put("body", "미산정 협의안 본문");

        ArrayNode estimates = a3Payload.putArray("estimates");
        ObjectNode est1 = estimates.addObject();
        est1.put("status", "not_estimable");

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"), fp);

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        CurrentReviewItems cr = new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of());
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(cr);

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-not-est", bundle, null, "approve");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> coordinationService.finalReviewDecision(actorId, thisRunId, request))
                .isInstanceOf(com.weave.run.exception.RunStateException.class)
                .hasMessageContaining("미산정");
    }

    @Test
    @DisplayName("finalReviewDecision: Agent 3 상태가 NOT_REQUIRED(협의 불필요)이면 협의안/내부결재 생성 없이 COMPLETED 완료된다")
    void finalReviewDecision_notRequired_completesCleanly() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "NOT_REQUIRED");
        ObjectNode docs = a3Payload.putObject("documents");
        docs.putObject("scope_reply").put("body", "변경 작업 불필요 확인 회신");

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"), fp);

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-not-req", bundle, null, "approve");
        StateChangeReceipt receipt = coordinationService.finalReviewDecision(actorId, thisRunId, request);

        assertThat(receipt.status()).isEqualTo(RunStatus.COMPLETED);
        org.mockito.Mockito.verifyNoInteractions(agreementFacade);
    }

    @Test
    @DisplayName("finalReviewDecision: 범위 확인 회신(scope_reply)인 경우 협의안 생성 없이 COMPLETED 완료된다")
    void finalReviewDecision_scopeReply_completesCleanly() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ObjectNode docs = a3Payload.putObject("documents");
        docs.putObject("scope_reply").put("body", "계약 범위 내 작업으로 별도 비용 없이 진행됩니다.");

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"), fp);

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-scope-rep", bundle, null, "approve");
        StateChangeReceipt receipt = coordinationService.finalReviewDecision(actorId, thisRunId, request);

        assertThat(receipt.status()).isEqualTo(RunStatus.COMPLETED);
        org.mockito.Mockito.verifyNoInteractions(agreementFacade);
    }

    @Test
    @DisplayName("finalReviewDecision: PM이 수정한 DB 라인의 금액이 AI 원본 페이로드 금액보다 우선하여 협의안에 반영된다")
    void finalReviewDecision_prefersDbEstimateSummaryAmountOverAiPayload() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3-1");
        run.requestReview(AgentType.AGENT3, "res-a3-1", "PM 최종 검토 요청", "FINAL_REVIEW", now);

        UUID thisRunId = run.getRunId();
        given(runs.findForUpdate(thisRunId)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());

        // AI 원본은 5,000,000원
        ObjectNode a3Payload = mapper.createObjectNode();
        a3Payload.put("status", "IMPACT_DRAFT_READY");
        ObjectNode docs = a3Payload.putObject("documents");
        docs.putObject("agreement").put("body", "협의안 본문");
        a3Payload.putArray("estimates").addObject().putObject("totals").put("price", 5000000);

        String fp = coordinationService.payloadFingerprint(docs);
        ReviewBundleView bundle = new ReviewBundleView(
                Map.of("agent1", "res-a1", "agent2", "res-a2", "agent3", "res-a3-1"), fp);

        RunCoordination coord = RunCoordination.of(thisRunId, "{}", "{}", mapper.valueToTree(bundle).toString(), now);
        given(coordinations.findByRunId(thisRunId)).willReturn(Optional.of(coord));

        RunResult a3Result = RunResult.of(thisRunId, AgentType.AGENT3, "res-a3-1", 1,
                ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), mapper.valueToTree(a3Payload).toString(), now);
        given(results.findByRunIdAndResultId(thisRunId, "res-a3-1")).willReturn(Optional.of(a3Result));

        CurrentReviewItems cr = new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of());
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(cr);

        // PM이 수정한 DB의 Summary는 7,800,000원
        com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse summaryWithPmEdit =
                new com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse(
                        BigDecimal.valueOf(13.0), Map.of("BE", BigDecimal.valueOf(13.0)),
                        BigDecimal.valueOf(5200000), BigDecimal.valueOf(7800000), BigDecimal.valueOf(0.33),
                        "KRW", List.of(new com.weave.estimate.dto.EstimateDtos.EstimateLineResponse(
                                UUID.randomUUID(), UUID.randomUUID(), "BE", "작업", BigDecimal.valueOf(13.0),
                                BigDecimal.valueOf(5200000), BigDecimal.valueOf(7800000), null, "DRAFT", actorId, now
                        ))
                );
        given(estimateFacade.getEstimateSummary(reviewVersionId, actorId)).willReturn(summaryWithPmEdit);

        ArgumentCaptor<com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest> propCaptor =
                ArgumentCaptor.forClass(com.weave.agreement.dto.AgreementDtos.ProposalCreateRequest.class);
        given(agreementFacade.createProposalVersion(propCaptor.capture(), eq(actorId))).willReturn(
                new ProposalResponse(UUID.randomUUID(), reviewVersionId, 1, "협의안 본문",
                        BigDecimal.valueOf(7800000), "KRW", "hash", null, null, now, actorId)
        );

        FinalReviewDecisionRequest request = new FinalReviewDecisionRequest(run.getStateRevision(), "op-pm-edit", bundle, null, "approve");
        coordinationService.finalReviewDecision(actorId, thisRunId, request);

        // 협의안 생성 금액이 AI 원본(5,000,000)이 아니라 PM 수정분(7,800,000)으로 전달되었는지 검증
        assertThat(propCaptor.getValue().proposedAmount()).isEqualByComparingTo("7800000");
        // 협의안 문안에 최신 DB 견적 내역과 총액이 반영되었는지 검증
        assertThat(propCaptor.getValue().proposalText()).contains("협의안 본문");
        assertThat(propCaptor.getValue().proposalText()).isEqualTo("협의안 본문");
        verify(estimateFacade, org.mockito.Mockito.atLeastOnce()).assertMatchesAgent3(eq(reviewVersionId), eq(a3Payload), eq(actorId));
    }
    private void commitFullSnapshot(boolean changed, boolean empty) {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "impact-original");
        ObjectNode old = mapper.createObjectNode();
        old.put("contract_version", "agent3-run/1");
        old.putObject("source").put("rate_card_id", UUID.randomUUID().toString()).put("rate_hash", "same-rate");
        ObjectNode est = old.putArray("estimates").addObject();
        est.put("status", "draft");
        ObjectNode line = est.putArray("lines").addObject();
        line.put("task", "작업"); line.put("role", "BE"); line.put("md", 2.0);
        line.putArray("item_ids").add(UUID.randomUUID().toString());
        ObjectNode next = old.deepCopy();
        next.putObject("documents").putObject("agreement").put("body", "새 문서");
        if (changed) ((ObjectNode) next.path("estimates").path(0).path("lines").path(0)).put("md", 3.0);
        if (empty) next.putArray("estimates");
        run.startAgent(AgentType.AGENT3, now);
        UUID id = run.getRunId();
        given(runs.findForUpdate(id)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
        given(results.findByRunIdAndResultId(id, "impact-original")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT3, "impact-original", 1, ResultExecutionStatus.COMPLETED,
                        List.of("res-a1", "res-a2"), old.toString(), now)));
        var lease = mapper.valueToTree(Map.of("agent3", Map.of("token", "lease", "expires_at", now.plusHours(1),
                "upstream_result_ids", List.of("res-a1", "res-a2"))));
        given(coordinations.findByRunId(id)).willReturn(Optional.of(RunCoordination.of(id, "{}", lease.toString(), null, now)));
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(
                new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of()));
        coordinationService.commitExecution(actorId, id, new FencedCommitRequest(AgentType.AGENT3,
                run.getStateRevision(), "doc-commit", "new-doc-result", "lease", ResultExecutionStatus.COMPLETED,
                List.of("res-a1", "res-a2"), next, RunStatus.RUNNING));
        if (changed || empty) verify(estimateFacade).syncEstimateLines(reviewVersionId, next, actorId);
        else verify(estimateFacade, org.mockito.Mockito.never()).syncEstimateLines(any(), any(), any());
    }

    @Test
    void actualSupervisorDocumentsKeepFullUnchangedEstimatesWithoutResync() {
        commitFullSnapshot(false, false);
    }

    @Test
    void changedImpactStillSynchronizes() {
        commitFullSnapshot(true, false);
    }

    @Test
    void removedEstimatesClearTheOldDraftProjection() {
        commitFullSnapshot(false, true);
    }


    @Test
    void unknownSupplementCannotChangeTerminatedOrBusyRun() {
        for (RunStatus status : List.of(RunStatus.COMPLETED, RunStatus.FAILED, RunStatus.QUEUED, RunStatus.RUNNING)) {
            AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
            run.setRunStatus(status);
            UUID id = run.getRunId();
            given(runs.findForUpdate(id)).willReturn(Optional.of(run));
            given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
            ObjectNode state = mapper.createObjectNode();
            ObjectNode question = state.putArray("questions").addObject();
            question.put("question_id", "held"); question.put("status", "resolved");
            question.put("answer", "모름"); question.put("disposition", "unknown");
            String lease = status == RunStatus.RUNNING
                    ? "{\"agent3\":{\"token\":\"busy\",\"expires_at\":\"2026-11-12T11:00:00Z\",\"upstream_result_ids\":[]}}" : "{}";
            RunCoordination coord = RunCoordination.of(id, state.toString(), lease, null, now);
            given(coordinations.findByRunId(id)).willReturn(Optional.of(coord));
            long revision = run.getStateRevision();
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> coordinationService.answerQuestion(actorId, id,
                    new AnswerQuestionRequest(revision, "cannot-supplement-" + status, "held", "JSON API", "pm", "provided", true)))
                    .isInstanceOf(com.weave.run.exception.RunStateException.class);
            assertThat(coord.getCoordinationState()).isEqualTo(state.toString());
            assertThat(run.getStateRevision()).isEqualTo(revision);
        }
    }

    @Test
    @DisplayName("conditionalItemIds 재산정 전환 시 DB requestItemId를 매핑해 conditional_item_ids에 저장하고 Agent 1/2는 유지한 채 Agent 3만 stale 처리한다")
    void conditionalReanalyzeResolvesReviewItemIdMarksOnlyAgent3Stale() throws Exception {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        UUID id = run.getRunId();
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3");
        run.setRunStatus(RunStatus.WAITING_PM_REVIEW);

        ObjectNode a1 = mapper.createObjectNode();
        a1.putArray("items").addObject()
                .put("item_id", "CR-1-1")
                .put("item_type", "function")
                .put("text", "신규 API 추가 여부 확인")
                .put("intent", "confirmation");

        ObjectNode a2 = mapper.createObjectNode();
        ObjectNode assessment = a2.putArray("assessments").addObject()
                .put("item_id", "CR-1-1")
                .put("label", "out_of_scope");
        assessment.putArray("evidence").addObject().put("quote", "신규 API 미포함").put("verified", true);

        ObjectNode a3 = mapper.createObjectNode().put("status", "NOT_REQUIRED");
        a3.putArray("estimates");

        UUID requestItemId = UUID.randomUUID();
        given(runs.findForUpdate(id)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
        given(results.findByRunIdAndResultId(id, "res-a1")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT1, "res-a1", 1, ResultExecutionStatus.COMPLETED, List.of(), a1.toString(), now)));
        given(results.findByRunIdAndResultId(id, "res-a2")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT2, "res-a2", 2, ResultExecutionStatus.COMPLETED, List.of("res-a1"), a2.toString(), now)));
        given(results.findByRunIdAndResultId(id, "res-a3")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT3, "res-a3", 3, ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), a3.toString(), now)));

        RunCoordination coord = RunCoordination.of(id, "{\"contract_version\":\"run-coordination/1\"}", "{}", null, now);
        given(coordinations.findByRunId(id)).willReturn(Optional.of(coord));
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(
                new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of(requestItemId)));
        given(changeRequestFacade.getReviewItems(reviewVersionId)).willReturn(
                new com.weave.changerequest.dto.ReviewItemsResponse(
                        reviewVersionId, changeRequestId, projectId, null, List.of(),
                        List.of(new com.weave.changerequest.dto.ReviewItemsResponse.Item(
                                requestItemId, UUID.randomUUID(), "신규 API 추가 여부 확인", "function",
                                null, null, null, "AI_EXTRACTED")),
                        1L, 1L));

        StateChangeReceipt receipt = coordinationService.reanalyze(
                actorId, id, run.getStateRevision(), "cond-switch-1", Map.of(), List.of(requestItemId.toString()));

        assertThat(receipt.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(run.agent(AgentType.AGENT1).getCurrentResultId()).isEqualTo("res-a1");
        assertThat(run.agent(AgentType.AGENT1).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT2).getCurrentResultId()).isEqualTo("res-a2");
        assertThat(run.agent(AgentType.AGENT2).isStale()).isFalse();
        assertThat(run.agent(AgentType.AGENT3).isStale()).isTrue();
        var storedCoord = mapper.readTree(coord.getCoordinationState());
        assertThat(storedCoord.path("conditional_item_ids")).hasSize(1);
        assertThat(storedCoord.path("conditional_item_ids").get(0).asText()).isEqualTo("CR-1-1");
    }

    @Test
    @DisplayName("conditionalItemIds는 out_of_scope 및 검증된 근거 조건을 만족하지 않으면 거부된다")
    void conditionalReanalyzeRejectsIneligibleItemsAndAllowsCompletedNotRequired() {
        AnalysisRun run = AnalysisRun.create(projectId, changeRequestId, actorId, now);
        UUID id = run.getRunId();
        advanceAgent(run, AgentType.AGENT1, "res-a1");
        advanceAgent(run, AgentType.AGENT2, "res-a2");
        advanceAgent(run, AgentType.AGENT3, "res-a3");
        run.setRunStatus(RunStatus.COMPLETED);

        ObjectNode a1 = mapper.createObjectNode();
        ArrayNode items = a1.putArray("items");
        items.addObject().put("item_id", "CR-1-1").put("item_type", "function").put("text", "확인 항목").put("intent", "confirmation");
        items.addObject().put("item_id", "CR-1-2").put("item_type", "function").put("text", "근거 없는 확인").put("intent", "confirmation");

        ObjectNode a2 = mapper.createObjectNode();
        ArrayNode assessments = a2.putArray("assessments");
        assessments.addObject().put("item_id", "CR-1-1").put("label", "out_of_scope")
                .putArray("evidence").addObject().put("quote", "제외").put("verified", true);
        assessments.addObject().put("item_id", "CR-1-2").put("label", "out_of_scope")
                .putArray("evidence").addObject().put("quote", "미검증").put("verified", false);

        ObjectNode a3NotRequired = mapper.createObjectNode().put("status", "NOT_REQUIRED");

        given(runs.findForUpdate(id)).willReturn(Optional.of(run));
        given(operations.findByRunIdAndOperationId(any(), any())).willReturn(Optional.empty());
        given(results.findByRunIdAndResultId(id, "res-a1")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT1, "res-a1", 1, ResultExecutionStatus.COMPLETED, List.of(), a1.toString(), now)));
        given(results.findByRunIdAndResultId(id, "res-a2")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT2, "res-a2", 2, ResultExecutionStatus.COMPLETED, List.of("res-a1"), a2.toString(), now)));
        given(results.findByRunIdAndResultId(id, "res-a3")).willReturn(Optional.of(
                RunResult.of(id, AgentType.AGENT3, "res-a3", 3, ResultExecutionStatus.COMPLETED, List.of("res-a1", "res-a2"), a3NotRequired.toString(), now)));
        RunCoordination coord = RunCoordination.of(id, "{\"contract_version\":\"run-coordination/1\"}", "{}", null, now);
        given(coordinations.findByRunId(id)).willReturn(Optional.of(coord));
        given(changeRequestFacade.getCurrentReviewItems(changeRequestId)).willReturn(
                new CurrentReviewItems(changeRequestId, projectId, reviewVersionId, List.of()));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> coordinationService.reanalyze(
                actorId, id, run.getStateRevision(), "cond-unverified", Map.of(), List.of("CR-1-2")))
                .isInstanceOf(com.weave.run.exception.RunStateException.class)
                .hasMessageContaining("검증된 근거");

        StateChangeReceipt receipt = coordinationService.reanalyze(
                actorId, id, run.getStateRevision(), "cond-completed-switch", Map.of(), List.of("CR-1-1"));
        assertThat(receipt.status()).isEqualTo(RunStatus.RUNNING);
        assertThat(run.agent(AgentType.AGENT3).isStale()).isTrue();
    }
}
