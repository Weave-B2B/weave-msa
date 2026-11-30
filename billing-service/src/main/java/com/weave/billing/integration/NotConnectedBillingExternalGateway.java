package com.weave.billing.integration;

import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.billing.exception.BillingErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Fallback;

/**
 * 임시 구현: 청구가 부르는 다른 서비스(합의·프로젝트·권한·감사)와 아직 연결되지 않았다.
 * 모놀리스에서는 각 파트 Facade를 직접 불렀지만, billing-service는 다른 서비스 코드를 쓸 수 없다.
 * 서비스 간 계약(HTTP API·이벤트)이 정해지면 이 클래스를 그 계약대로 호출하는 구현으로 바꾼다.
 */
@Component
@Fallback
public class NotConnectedBillingExternalGateway implements BillingExternalGateway {

    @Override
    public AgreementItemSnapshot getAgreementItem(UUID agreementItemId) {
        throw notConnected("합의 항목 조회");
    }

    @Override
    public UUID getAgreementProjectId(UUID agreementId) {
        throw notConnected("합의의 프로젝트 조회");
    }

    @Override
    public void assertProjectAccess(UUID actorId, UUID projectId) {
        throw notConnected("프로젝트 접근 권한 확인");
    }

    @Override
    public void assertCanApprove(UUID actorId, UUID projectId) {
        throw notConnected("검수 권한 확인");
    }

    @Override
    public void assertCanExecute(UUID actorId, UUID projectId) {
        throw notConnected("실행 권한 확인");
    }
    @Override public void validateInvoicePermission(UUID actorId, UUID projectId) { throw notConnected("청구서 권한 확인"); }

    @Override
    public void assertCanManageInvoice(UUID actorId, UUID projectId) {
        throw notConnected("청구서 관리 권한 확인");
    }

    @Override
    public void assertCanIssueInvoice(UUID actorId, UUID projectId) {
        throw notConnected("청구서 발행 권한 확인");
    }

    @Override
    public void validateJobRole(UUID projectId, UUID jobRoleId) {
        throw notConnected("직군 확인");
    }

    @Override
    public void validateAcceptanceEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        throw notConnected("검수 근거 파일 확인");
    }

    @Override
    public void validateBillingEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        throw notConnected("청구 근거 파일 확인");
    }

    @Override
    public void recordAudit(UUID projectId, String targetType, UUID targetId, String action,
            UUID actorId, String reason, Map<String, Object> before, Map<String, Object> after) {
        throw notConnected("감사 기록");
    }
    @Override public FinancialContext financialContext(UUID projectId) { throw notConnected("재무 컨텍스트 조회"); }
    @Override public Optional<FinancialBasis> financialBasis(UUID projectId) { throw notConnected("재무 기준 조회"); }
    @Override public List<FinalizedAmount> listFinalizedAmounts(UUID projectId) { throw notConnected("최종 합의 금액 조회"); }
    @Override public List<FinalizedBudgetItem> finalizedBudgetItems(UUID projectId) { throw notConnected("최종 합의 항목 조회"); }
    @Override public RequestItemContext getRequestItemContext(UUID requestItemId) { throw notConnected("요청 항목 컨텍스트 조회"); }
    @Override public EstimateSummary getEstimateSummary(UUID reviewVersionId, UUID actorId) { throw notConnected("견적 요약 조회"); }

    private static BusinessException notConnected(String operation) {
        return new BusinessException(BillingErrorCode.EXTERNAL_NOT_CONNECTED,
                "다른 서비스와 아직 연결되지 않았습니다: " + operation);
    }
}
