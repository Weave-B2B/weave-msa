package com.weave.billing.integration;
import com.weave.billing.dto.AgreementItemSnapshot;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class UnavailableBillingExternalGateway implements BillingExternalGateway {
    private BusinessException unavailable() {
        return new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "F 외부 연동 어댑터가 아직 구성되지 않았습니다.");
    }
    public AgreementItemSnapshot getAgreementItem(UUID id) { throw unavailable(); }
    public void assertProjectAccess(UUID actorId, UUID projectId) { throw unavailable(); }
    public void assertCanApprove(UUID actorId, UUID projectId) { throw unavailable(); }
    public void validateJobRole(UUID projectId, UUID roleId) { throw unavailable(); }
    public void validateEvidenceFile(UUID projectId, UUID fileId) { throw unavailable(); }
}
