package com.weave.scope.service;

import com.weave.global.exception.BusinessException;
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
import java.util.stream.Collectors;

/**
 * C-09: 범위 판단 확정, C-10: 범위 판단 이력 조회
 *
 * G의 프로젝트 접근 권한·감사 기록, B의 요청 항목 확인은 Facade 연동 후 추가한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JudgmentService {

    private final PmJudgmentRepository pmJudgmentRepository;
    private final JudgmentEvidenceRepository judgmentEvidenceRepository;
    private final ItemEvidenceRepository itemEvidenceRepository;

    @Transactional
    public JudgmentResponse create(
            UUID projectId,
            UUID requestItemId,
            UUID actorMemberId,
            CreateJudgmentRequest request
    ) {
        // TODO(G): 경로 프로젝트 접근 권한 확인
        // TODO(B): 요청 항목 존재·경로 프로젝트 소속 확인 (아니면 404), 검토 버전 동결이면 ScopeErrorCode.REVIEW_VERSION_FROZEN

        List<UUID> evidenceIds = request.evidenceIds() == null ? List.of() : request.evidenceIds();
        if (new HashSet<>(evidenceIds).size() != evidenceIds.size()) {
            throw new BusinessException(ScopeErrorCode.EVIDENCE_IDS_DUPLICATED);
        }

        List<ItemEvidence> evidences = findSelectableEvidences(requestItemId, evidenceIds);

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

        // TODO(G): 감사 기록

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

    public JudgmentHistoryResponse findHistory(UUID projectId, UUID requestItemId) {
        // TODO(G): 경로 프로젝트 접근 권한 확인
        // TODO(B): 요청 항목 존재·경로 프로젝트 소속 확인 (아니면 404)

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
