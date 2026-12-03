package com.weave.changerequest.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.changerequest.repository.ChangeRequestFavoriteRepository;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** 변경 요청 즐겨찾기 — 조회 권한이 있는 프로젝트 멤버가 자기 즐겨찾기만 바꾼다. 휴지통 요청은 바꿀 수 없다 */
@Service
@RequiredArgsConstructor
public class ChangeRequestFavoriteService {

    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeRequestFavoriteRepository favoriteRepository;
    private final ChangeIdentityGateway commonFacade;

    @Transactional
    public void setFavorite(UUID projectId, UUID changeRequestId, UUID actorMemberId, boolean favorite) {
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
        if (favorite) {
            favoriteRepository.add(changeRequestId, actorMemberId);
        } else {
            favoriteRepository.remove(changeRequestId, actorMemberId);
        }
    }
}
