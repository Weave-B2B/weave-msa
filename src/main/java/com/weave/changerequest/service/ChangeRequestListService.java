package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ChangeRequestSpecifications;
import com.weave.common.facade.CommonFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.facade.ProjectFacade;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * CR-02: 프로젝트별 변경 요청 목록 조회.
 *
 * A의 프로젝트 존재 확인과 G의 프로젝트 접근 검사를 사용한다.
 * 실제 인증 연결, 역할별 정책, 표시 정보는 추후 연동한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestListService {

    private final ChangeRequestRepository changeRequestRepository;
    private final Validator validator;
    private final ProjectFacade projectFacade;
    private final CommonFacade commonFacade;

    public ChangeRequestListResponse getList(
            UUID projectId,
            UUID actorMemberId,
            ChangeRequestListQuery query
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        if (projectId == null || query == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var violations = validator.validate(query);

        if (!violations.isEmpty()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    violations.iterator().next().getMessage()
            );
        }

        if ((query.progressStatus() != null
                && query.progressStatus().isBlank())
                || (query.priority() != null
                && query.priority().isBlank())) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "상태와 우선순위는 공백일 수 없습니다."
            );
        }

        if (query.createdFrom() != null
                && query.createdTo() != null
                && !query.createdFrom().isBefore(query.createdTo())) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "등록일 종료 시각은 시작 시각보다 뒤여야 합니다."
            );
        }

        projectFacade.requireProject(projectId);
        commonFacade.assertProjectAccess(actorMemberId, projectId);

        var pageable = PageRequest.of(
                query.page(),
                query.size(),
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("changeRequestId")
                )
        );

        var result = changeRequestRepository.findAll(
                ChangeRequestSpecifications.forProject(projectId, query),
                pageable
        );

        var items = result.getContent().stream()
                .map(changeRequest ->
                        new ChangeRequestListResponse.ItemResponse(
                                changeRequest.getChangeRequestId(),
                                changeRequest.getProjectId(),
                                changeRequest.getCompanyMemberId(),
                                changeRequest.getCrNumber(),
                                changeRequest.getChangeRequestTitle(),
                                changeRequest.getPriority(),
                                changeRequest.getProgressStatus(),
                                changeRequest.getNeedsReanalysis(),
                                changeRequest.getCreatedAt()
                        ))
                .toList();

        return new ChangeRequestListResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext()
        );
    }
}