package com.weave.scope.service;

import com.weave.scope.integration.ScopeIdentityGateway.AuditRecord;
import com.weave.scope.integration.ScopeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.scope.integration.ScopeProjectGateway.ProjectMembershipContext;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.entity.ItemEvidence;
import com.weave.scope.entity.PmJudgment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * C파트 변경 작업의 감사 기록 (G CommonFacade.recordAudit)
 *
 * 부른 쪽 트랜잭션에 함께 묶인다 → 감사 기록이 실패하면 C 저장도 취소된다.
 * C에는 회사 ID가 없어서 A에서 프로젝트의 회사 ID를 구해 넘긴다.
 */
@Component
@RequiredArgsConstructor
public class ScopeAuditRecorder {

    static final String TARGET_PM_JUDGMENT = "PM_JUDGMENT";
    static final String TARGET_ITEM_EVIDENCE = "ITEM_EVIDENCE";
    static final String ACTION_CREATE = "CREATE";
    static final String ACTION_EXCLUDE = "EXCLUDE";

    private final ScopeIdentityGateway commonFacade;
    private final ScopeProjectGateway projectFacade;

    /** C-09: before = 직전 판단 (없으면 비움), after = 새 판단 */
    public void recordJudgment(UUID projectId, UUID actorMemberId, PmJudgment previous, PmJudgment saved,
                               List<UUID> evidenceIds) {
        Map<String, Object> after = judgmentValues(saved);
        after.put("evidenceIds", evidenceIds.stream().map(UUID::toString).toList());

        commonFacade.recordAudit(new AuditRecord(
                companyIdOf(projectId),
                projectId,
                TARGET_PM_JUDGMENT,
                saved.getPmJudgmentId(),
                ACTION_CREATE,
                actorMemberId,
                previous == null ? Map.of() : judgmentValues(previous),
                after,
                null,
                saved.getJudgedAt()
        ));
    }

    /** C-07: before 없음, after = 추가한 근거 */
    public void recordEvidenceCreated(UUID projectId, UUID actorMemberId, ItemEvidence evidence) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("itemEvidenceId", evidence.getItemEvidenceId().toString());
        after.put("requestItemId", evidence.getRequestItemId().toString());
        after.put("documentChunkId", evidence.getDocumentChunkId().toString());
        after.put("quote", evidence.getQuote());
        after.put("evidenceOrigin", evidence.getEvidenceOrigin().name());
        after.put("conflictType", evidence.getConflictType() == null ? null : evidence.getConflictType().name());
        after.put("locationVerified", evidence.getLocationVerified());

        commonFacade.recordAudit(new AuditRecord(
                companyIdOf(projectId),
                projectId,
                TARGET_ITEM_EVIDENCE,
                evidence.getItemEvidenceId(),
                ACTION_CREATE,
                actorMemberId,
                Map.of(),
                after,
                null,
                evidence.getCreatedAt()
        ));
    }

    /** C-08: before = 제외 전, after = 제외 기록, reason = 제외 사유 */
    public void recordEvidenceExcluded(UUID projectId, UUID actorMemberId, ItemEvidence evidence) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("excluded", false);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("excluded", true);
        after.put("requestItemId", evidence.getRequestItemId().toString());
        after.put("excludedBy", evidence.getExcludedBy().toString());
        after.put("excludedAt", evidence.getExcludedAt().toString());

        commonFacade.recordAudit(new AuditRecord(
                companyIdOf(projectId),
                projectId,
                TARGET_ITEM_EVIDENCE,
                evidence.getItemEvidenceId(),
                ACTION_EXCLUDE,
                actorMemberId,
                before,
                after,
                evidence.getExclusionReason(),
                evidence.getExcludedAt()
        ));
    }

    // 값이 null일 수 있어 Map.of 대신 LinkedHashMap. JSON으로 저장되므로 UUID·enum은 문자열로
    private Map<String, Object> judgmentValues(PmJudgment judgment) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("pmJudgmentId", judgment.getPmJudgmentId().toString());
        values.put("requestItemId", judgment.getRequestItemId().toString());
        values.put("scopeStatus", judgment.getScopeStatus().name());
        values.put("judgmentReason", judgment.getJudgmentReason());
        return values;
    }

    private UUID companyIdOf(UUID projectId) {
        return projectFacade.findMembershipContext(projectId)
                .map(ProjectMembershipContext::companyId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }
}
