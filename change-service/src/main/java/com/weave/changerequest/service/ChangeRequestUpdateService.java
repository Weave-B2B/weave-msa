package com.weave.changerequest.service;

import com.weave.changerequest.dto.UpdateChangeRequestRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestUpdateService {

    private final ChangeRequestAuditService audit;

    private final ChangeIdentityGateway commonFacade;

    private final ChangeRequestRepository changeRequestRepository;
    private final Validator validator;

    /**
     * CR-05: 변경 요청 기본 정보 수정.
     *
     * G의 수정·배정 권한과 담당자 검증을 거쳐 변경 전후 감사 기록을 저장한다.
     */
    @Transactional
    public void update(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            UpdateChangeRequestRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null || request == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var violations = validator.validate(request);

        if (!violations.isEmpty()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    violations.iterator().next().getMessage()
            );
        }

        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);
        if (request.assigneeMemberId() != null || request.unassignAssignee()) {
            commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.ASSIGN);
        }
        if (request.assigneeMemberId() != null) {
            commonFacade.validateAssignee(projectId, request.assigneeMemberId());
        }
        var changeRequest = changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        var before = audit.basicState(changeRequest);

        changeRequest.updateBasicInformation(
                request.title(),
                request.priority(),
                request.assigneeMemberId(),
                request.unassignAssignee()
        );
        var after = audit.basicState(changeRequest);
        if (!before.equals(after)) {
            audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId,
                    "UPDATE", before, after, null, java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        }
    }
}