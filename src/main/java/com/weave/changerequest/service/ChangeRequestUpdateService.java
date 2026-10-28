package com.weave.changerequest.service;

import com.weave.changerequest.dto.UpdateChangeRequestRequest;
import com.weave.changerequest.repository.ChangeRequestRepository;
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

    private final ChangeRequestRepository changeRequestRepository;
    private final Validator validator;

    /**
     * CR-05: 변경 요청 기본 정보 수정.
     *
     * G 연동 시 추가할 검증:
     * - 요청자의 회사·프로젝트 수정 권한
     * - 담당자 배정 가능 여부
     * - 변경 전후 값과 행위자의 감사 기록
     */
    @Transactional
    public void update(
            UUID projectId,
            UUID changeRequestId,
            UpdateChangeRequestRequest request
    ) {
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

        var changeRequest = changeRequestRepository.findById(changeRequestId)
                .filter(entity -> projectId.equals(entity.getProjectId()))
                .orElseThrow(() ->
                        new BusinessException(GlobalErrorCode.NOT_FOUND));

        changeRequest.updateBasicInformation(
                request.title(),
                request.priority(),
                request.assigneeMemberId(),
                request.unassignAssignee()
        );
    }
}