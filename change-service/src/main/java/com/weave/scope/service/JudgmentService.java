package com.weave.scope.service;

import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.scope.analysis.ScopeAnalysisResult;
import com.weave.scope.analysis.ScopeAnalysisResultReader;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.CreateJudgmentRequest;
import com.weave.scope.dto.JudgmentHistoryResponse;
import com.weave.scope.dto.JudgmentResponse;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.JudgmentEvidence;
import com.weave.scope.entity.PmJudgment;
import com.weave.scope.exception.ScopeErrorCode;
import com.weave.scope.repository.ItemEvidenceRepository;
import com.weave.scope.repository.JudgmentEvidenceRepository;
import com.weave.scope.repository.PmJudgmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * C-09: 범위 판단 확정, C-10: 범위 판단 이력 조회, ScopeFacade.getConfirmedJudgments: 검토 버전의 항목별 현재 판단 (E)
 *
 * 판단 저장(C-09)은 G 감사 기록과 한 트랜잭션이다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JudgmentService {

    private final PmJudgmentRepository pmJudgmentRepository;
    private final JudgmentEvidenceRepository judgmentEvidenceRepository;
    private final ItemEvidenceRepository itemEvidenceRepository;
    private final ChangeRequestFacade changeRequestFacade;
    private final ScopeAccessChecker scopeAccessChecker;
    private final ScopeAuditRecorder scopeAuditRecorder;
    private final AiAnalysisFacade aiAnalysisFacade;
    private final ScopeAnalysisResultReader resultReader;

    @Transactional
    public JudgmentResponse create(
            UUID projectId,
            UUID requestItemId,
            UUID actorMemberId,
            CreateJudgmentRequest request
    ) {
        scopeAccessChecker.requireEditableItem(actorMemberId, projectId, requestItemId);

        List<UUID> evidenceIds = request.evidenceIds() == null ? List.of() : request.evidenceIds();
        if (new HashSet<>(evidenceIds).size() != evidenceIds.size()) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_IDS_DUPLICATED);
        }

        List<ItemEvidence> evidences = findSelectableEvidences(requestItemId, evidenceIds);

        // 감사 기록의 "변경 전" 값. 새 판단을 저장하기 전에 조회한다
        PmJudgment previous = pmJudgmentRepository.findLatestByRequestItemIds(List.of(requestItemId)).stream()
                .findFirst()
                .orElse(null);

        PmJudgment judgment = pmJudgmentRepository.save(PmJudgment.create(
                requestItemId,
                actorMemberId,
                request.scopeStatus(),
                request.judgmentReason(),
                OffsetDateTime.now(ZoneOffset.UTC)
        ));

        judgmentEvidenceRepository.saveAll(evidences.stream()
                .map(evidence -> JudgmentEvidence.create(judgment, evidence))
                .toList());

        scopeAuditRecorder.recordJudgment(projectId, actorMemberId, previous, judgment, evidenceIds);

        return new JudgmentResponse(
                judgment.getPmJudgmentId(),
                judgment.getRequestItemId(),
                judgment.getScopeStatus(),
                judgment.getJudgmentReason(),
                judgment.getCompanyMemberId(),
                judgment.getJudgedAt(),
                evidenceIds
        );
    }

    public JudgmentHistoryResponse findHistory(UUID projectId, UUID requestItemId, UUID actorMemberId) {
        // 조회라서 동결된 검토 버전도 볼 수 있다
        scopeAccessChecker.requireItem(actorMemberId, projectId, requestItemId);

        List<PmJudgment> judgments = pmJudgmentRepository.findByRequestItemIdOrderByJudgedAtDescPmJudgmentIdDesc(requestItemId);
        if (judgments.isEmpty()) {
            return new JudgmentHistoryResponse(requestItemId, List.of());
        }

        Map<UUID, List<JudgmentHistoryResponse.Evidence>> evidencesByJudgment = judgmentEvidenceRepository
                .findAllWithEvidenceByPmJudgmentIds(judgments.stream().map(PmJudgment::getPmJudgmentId).toList())
                .stream()
                .collect(Collectors.groupingBy(
                        link -> link.getPmJudgment().getPmJudgmentId(),
                        Collectors.mapping(link -> toEvidence(link.getItemEvidence()), Collectors.toList())
                ));

        // 목록이 최신순이므로 판단 번호는 뒤에서부터 1
        List<JudgmentHistoryResponse.Judgment> history = new ArrayList<>();
        for (int i = 0; i < judgments.size(); i++) {
            PmJudgment judgment = judgments.get(i);
            history.add(new JudgmentHistoryResponse.Judgment(
                    judgment.getPmJudgmentId(),
                    judgments.size() - i,
                    judgment.getScopeStatus(),
                    judgment.getJudgmentReason(),
                    judgment.getCompanyMemberId(),
                    judgment.getJudgedAt(),
                    evidencesByJudgment.getOrDefault(judgment.getPmJudgmentId(), List.of())
            ));
        }

        return new JudgmentHistoryResponse(requestItemId, history);
    }

    public List<ConfirmedJudgmentView> getConfirmedJudgments(UUID reviewVersionId) {
        // 입력 오류는 호출 측(다른 파트 코드) 버그라 API 오류 코드가 아니라 IllegalArgumentException으로 막는다
        if (reviewVersionId == null) {
            throw new IllegalArgumentException("reviewVersionId가 null입니다");
        }

        // 없는 검토 버전이면 B가 BusinessException(NOT_FOUND)을 던진다
        List<ReviewItemsResponse.Item> items = changeRequestFacade.getReviewItems(reviewVersionId).items();
        if (items.isEmpty()) {
            return List.of();
        }

        Map<UUID, PmJudgment> latestByItem = pmJudgmentRepository
                .findLatestByRequestItemIds(items.stream().map(ReviewItemsResponse.Item::requestItemId).toList())
                .stream()
                .collect(Collectors.toMap(PmJudgment::getRequestItemId, Function.identity()));

        Map<UUID, String> approvedChangeRefs = findApprovedChangeRefs(reviewVersionId);
        return items.stream()
                .map(item -> {
                    PmJudgment judgment = latestByItem.get(item.requestItemId());
                    if (judgment == null) {
                        return new ConfirmedJudgmentView(
                                item.requestItemId(), item.stableItemKey(), null, null, null,
                                approvedChangeRefs.get(item.requestItemId()), null);
                    }
                    return new ConfirmedJudgmentView(
                            item.requestItemId(),
                            item.stableItemKey(),
                            judgment.getPmJudgmentId(),
                            judgment.getScopeStatus(),
                            judgment.getJudgmentReason(),
                            approvedChangeRefs.get(item.requestItemId()),
                            judgment.getJudgedAt()
                    );
                })
                .toList();
    }

    // 검토 버전의 가장 최근 완료 범위 분석에서 APPROVED_CHANGE 항목의 변경합의서 참조. E 확인은 결과를 받을 때 끝난 값이다
    private Map<UUID, String> findApprovedChangeRefs(UUID reviewVersionId) {
        LatestAnalysisView latest = aiAnalysisFacade
                .getLatestAnalyses(List.of(reviewVersionId), ScopeAnalysisService.ANALYSIS_TYPE)
                .get(reviewVersionId);
        AiAnalysisView completed = latest == null ? null : latest.latestCompleted();
        if (completed == null) {
            return Map.of();
        }
        return resultReader.read(completed.result()).assessments().stream()
                .filter(a -> a.label() == AiScopeLabel.APPROVED_CHANGE && a.approvedChangeRef() != null)
                .collect(Collectors.toMap(ScopeAnalysisResult.Assessment::requestItemId,
                        ScopeAnalysisResult.Assessment::approvedChangeRef));
    }

    private JudgmentHistoryResponse.Evidence toEvidence(ItemEvidence evidence) {
        return new JudgmentHistoryResponse.Evidence(
                evidence.getItemEvidenceId(),
                evidence.getDocumentChunkId(),
                evidence.getQuote(),
                evidence.getEvidenceOrigin(),
                evidence.getExcludedAt() != null,
                evidence.getExcludedAt(),
                evidence.getExcludedBy(),
                evidence.getExclusionReason()
        );
    }

    // 판단 근거로 고를 수 있는 근거만 통과: 존재 → 같은 요청 항목 → 제외되지 않음 순으로 검사
    private List<ItemEvidence> findSelectableEvidences(UUID requestItemId, List<UUID> evidenceIds) {
        if (evidenceIds.isEmpty()) {
            return List.of();
        }

        List<ItemEvidence> evidences = itemEvidenceRepository.findAllById(evidenceIds);
        if (evidences.size() != evidenceIds.size()) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_NOT_FOUND);
        }
        if (evidences.stream().anyMatch(evidence -> !requestItemId.equals(evidence.getRequestItemId()))) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_ITEM_MISMATCH);
        }
        if (evidences.stream().anyMatch(evidence -> evidence.getExcludedAt() != null)) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_EXCLUDED);
        }

        return evidences;
    }
}
