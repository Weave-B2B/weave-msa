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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 신규 변경 요청 알림 — 회사 구성원이 된 뒤 등록되고 로그인 사용자가 아직 열지 않은 요청,
 * 또는 마지막으로 연 뒤에 메일 회신이 들어온 요청이 신규다.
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
        Set<UUID> projectIds = readableProjectIds(actorMemberId);
        if (projectIds.isEmpty()) {
            return 0;
        }
        return viewRepository.countNew(actorMemberId, projectIds, ProgressStatuses.CLOSED_STATUSES,
                commonFacade.getMemberJoinedAt(actorMemberId));
    }

    /** 참여 중인 프로젝트별 신규 요청 수. 신규가 없는 프로젝트는 빠진다 */
    @Transactional(readOnly = true)
    public Map<UUID, Long> countNewByProject(UUID actorMemberId) {
        Set<UUID> projectIds = readableProjectIds(actorMemberId);
        if (projectIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> counts = new LinkedHashMap<>();
        for (Object[] row : viewRepository.countNewByProject(actorMemberId, projectIds, ProgressStatuses.CLOSED_STATUSES,
                commonFacade.getMemberJoinedAt(actorMemberId))) {
            counts.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    /** 참여 중인 프로젝트별 신규 요청 중 문의·일정 수 (#147). 없는 프로젝트는 빠진다 */
    @Transactional(readOnly = true)
    public Map<UUID, Long> countNewInquiriesByProject(UUID actorMemberId) {
        Set<UUID> projectIds = readableProjectIds(actorMemberId);
        if (projectIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> counts = new LinkedHashMap<>();
        for (Object[] row : viewRepository.countNewInquiriesByProject(actorMemberId, projectIds,
                ProgressStatuses.CLOSED_STATUSES, commonFacade.getMemberJoinedAt(actorMemberId))) {
            counts.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    private Set<UUID> readableProjectIds(UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        Set<UUID> projectIds = commonFacade.getProjectIdsOf(actorMemberId);
        if (!projectIds.isEmpty()) {
            // 참여 목록은 회원 상태를 보지 않으므로, 한 프로젝트의 조회 권한 검사로 활성 회원인지 확인한다
            commonFacade.assertChangeRequestPermission(actorMemberId, projectIds.iterator().next(), ChangeRequestAction.READ);
        }
        return projectIds;
    }

    /** 목록 요청 중 신규인 요청 ID */
    @Transactional(readOnly = true)
    public Set<UUID> newIds(UUID actorMemberId, List<ChangeRequest> content) {
        if (content.isEmpty()) {
            return Set.of();
        }
        return newIds(actorMemberId, content, commonFacade.getMemberJoinedAt(actorMemberId));
    }

    /** identity 조회를 끝낸 목록에서 가입 시각을 값으로 전달한다. */
    @Transactional(readOnly = true)
    public Set<UUID> newIds(UUID actorMemberId, List<ChangeRequest> content, java.time.OffsetDateTime joinedAt) {
        if (content.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(viewRepository.findNewIds(actorMemberId,
                content.stream().map(ChangeRequest::getChangeRequestId).toList(),
                ProgressStatuses.CLOSED_STATUSES, joinedAt));
    }
}
