package com.weave.estimate.facade;

import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * D파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 estimate의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.estimate.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class EstimateFacade {

    private final InternalApprovalRepository internalApprovalRepository;

    public InternalApprovalView requireApproved(UUID internalApprovalId, UUID proposalVersionId) {
        var approval = internalApprovalRepository.findById(internalApprovalId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "내부 승인을 찾을 수 없습니다."));
        if (!approval.getProposalVersionId().equals(proposalVersionId)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "내부 승인과 협의안 버전이 일치하지 않습니다.");
        }
        if (!"APPROVED".equals(approval.getInternalApprovalStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "내부 승인 완료 후 고객에게 전달할 수 있습니다.");
        }
        return toView(approval);
    }

    public InternalApprovalView get(UUID internalApprovalId) {
        return internalApprovalRepository.findById(internalApprovalId).map(this::toView)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "내부 승인을 찾을 수 없습니다."));
    }

    public List<InternalApprovalView> findByProposalVersionIds(Collection<UUID> proposalVersionIds) {
        return internalApprovalRepository.findByProposalVersionIdIn(proposalVersionIds).stream()
                .map(this::toView).toList();
    }

    private InternalApprovalView toView(com.weave.estimate.entity.InternalApproval approval) {
        return new InternalApprovalView(approval.getInternalApprovalId(), approval.getProposalVersionId(),
                approval.getInternalApprovalStatus());
    }
}
