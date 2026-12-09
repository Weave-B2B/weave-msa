package com.weave.changerequest.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ProgressStatuses;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ChangeRequestViewRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 신규 변경 요청 알림 — 회사 구성원이 된 뒤 등록되고 로그인 사용자가 아직 열지 않은 요청이 신규다.
 * 사이드바 "변경 요청" 숫자와 수신함 NEW 표시에 쓴다.
 */
@Service
@RequiredArgsConstructor
public class ChangeRequestViewService {

    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeRequestViewRepository viewRepository;
    private final ChangeIdentityGateway commonFacade;

    /** 요청을 열었다 (조회 권한이 있는 프로젝트의 휴지통에 없는 요청) */
    @Transactional
    public void markViewed(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        changeRequestRepository.findActiveById(changeRequestId)
                .filter(cr -> projectId.equals(cr.getProjectId()))
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        viewRepository.markViewed(changeRequestId, actorMemberId);
    }

    /** 직접 등록한 요청은 등록한 사람에게 신규로 띄우지 않는다 (권한은 등록에서 확인했다) */
    @Transactional
    public void markCreated(UUID changeRequestId, UUID actorMemberId) {
        viewRepository.markViewed(changeRequestId, actorMemberId);
    }

    /** 참여 중인 프로젝트의 신규 요청 수 */
    @Transactional(readOnly = true)
    public long countNew(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        Set<UUID> projectIds = commonFacade.getProjectIdsOf(actorMemberId);
        if (projectIds.isEmpty()) {
            return 0;
        }
        // 참여 목록은 회원 상태를 보지 않으므로, 한 프로젝트의 조회 권한 검사로 활성 회원인지 확인한다
        commonFacade.assertChangeRequestPermission(actorMemberId, projectIds.iterator().next(), ChangeRequestAction.READ);
        return viewRepository.countNew(actorMemberId, projectIds, ProgressStatuses.CLOSED_STATUSES,
                commonFacade.getMemberJoinedAt(actorMemberId));
    }

    /** 목록 요청 중 신규인 요청 ID */
    @Transactional(readOnly = true)
    public Set<UUID> newIds(UUID actorMemberId, List<ChangeRequest> content) {
        if (content.isEmpty()) {
            return Set.of();
        }
        var since = commonFacade.getMemberJoinedAt(actorMemberId);
        Set<UUID> viewed = new HashSet<>(viewRepository.findViewedIds(actorMemberId,
                content.stream().map(ChangeRequest::getChangeRequestId).toList()));
        return content.stream()
                .filter(cr -> cr.getCreatedAt() != null && cr.getCreatedAt().isAfter(since))
                .filter(cr -> !ProgressStatuses.CLOSED_STATUSES.contains(cr.getProgressStatus()))
                .map(ChangeRequest::getChangeRequestId)
                .filter(id -> !viewed.contains(id))
                .collect(Collectors.toSet());
    }
}
