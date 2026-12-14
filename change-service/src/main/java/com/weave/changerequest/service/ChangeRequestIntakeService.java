package com.weave.changerequest.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ProgressStatuses;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.facade.OrchestrationFacade;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수집 메일 분류 확인 (#85). 사람이 변경요청 여부를 정한다. 권한은 휴지통 이동·복원과 같은 등록 권한(CREATE).
 * - 제외: DISMISSED (목록·집계 기본 제외). AI 분석(Run)을 시작한 요청은 제외하지 않는다
 * - 확정: 제외돼 있던 요청은 초기 상태로 복원. 항목 분해는 화면에서 기존 분해 API로 요청한다
 */
@Service
@Transactional
public class ChangeRequestIntakeService {

    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeIdentityGateway commonFacade;
    private final ChangeRequestAuditService audit;
    private final OrchestrationFacade orchestrationFacade;
    private final String initialProgressStatus;

    public ChangeRequestIntakeService(ChangeRequestRepository changeRequestRepository,
                                      ChangeIdentityGateway commonFacade,
                                      ChangeRequestAuditService audit,
                                      OrchestrationFacade orchestrationFacade,
                                      @Value("${weave.changerequest.initial-progress-status:RECEIVED}") String initialProgressStatus) {
        this.changeRequestRepository = changeRequestRepository;
        this.commonFacade = commonFacade;
        this.audit = audit;
        this.orchestrationFacade = orchestrationFacade;
        this.initialProgressStatus = initialProgressStatus;
    }

    public void dismiss(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        ChangeRequest cr = load(projectId, changeRequestId, actorMemberId);
        if (orchestrationFacade.hasRun(changeRequestId)) {
            throw new BusinessException(ChangeRequestErrorCode.ANALYSIS_STARTED);
        }
        var before = audit.basicState(cr);
        cr.changeProgressStatus(ProgressStatuses.DISMISSED);
        cr.confirmIntake();
        audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId, "DISMISS",
                before, audit.basicState(cr), null, OffsetDateTime.now(ZoneOffset.UTC));
    }

    public void accept(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        ChangeRequest cr = load(projectId, changeRequestId, actorMemberId);
        var before = audit.basicState(cr);
        if (ProgressStatuses.DISMISSED.equals(cr.getProgressStatus())) {
            cr.changeProgressStatus(initialProgressStatus);
        }
        cr.confirmIntake();
        audit.record(projectId, actorMemberId, "CHANGE_REQUEST", changeRequestId, "ACCEPT_INTAKE",
                before, audit.basicState(cr), null, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private ChangeRequest load(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.CREATE);
        return changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
    }
}
