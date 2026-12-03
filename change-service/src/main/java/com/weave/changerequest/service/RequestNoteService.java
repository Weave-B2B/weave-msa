package com.weave.changerequest.service;

import com.weave.changerequest.dto.CreateRequestNoteRequest;
import com.weave.changerequest.dto.RequestNoteListResponse;
import com.weave.changerequest.dto.RequestNoteResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestNote;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestNoteRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * CR-06: 메모 추가
 * CR-07: 메모 목록 조회
 *
 * G의 프로젝트 권한·감사 기록을 함께 처리한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RequestNoteService {

    private final ChangeRequestAuditService audit;

    private final ChangeIdentityGateway commonFacade;

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestNoteRepository requestNoteRepository;
    private final Validator validator;

    @Transactional
    public RequestNoteResponse create(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            CreateRequestNoteRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        if (request == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var violations = validator.validate(request);

        if (!violations.isEmpty()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    violations.iterator().next().getMessage()
            );
        }

        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);

        ChangeRequest changeRequest = findRequest(
                projectId,
                changeRequestId
        );

        RequestNote note = RequestNote.create(
                changeRequest,
                actorMemberId,
                request.body(),
                OffsetDateTime.now(ZoneOffset.UTC)
        );

        RequestNote savedNote = requestNoteRepository.save(note);

        var after = audit.snapshot(toResponse(savedNote));
        after.put("changeRequestId", changeRequestId);
        audit.record(projectId, actorMemberId, "REQUEST_NOTE", savedNote.getRequestNoteId(),
                "CREATE", java.util.Map.of(), after, null, savedNote.getNoteCreatedAt());
        return toResponse(savedNote);
    }

    public RequestNoteListResponse getList(
            UUID projectId, UUID changeRequestId, UUID actorMemberId, int page, int size
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        return getList(projectId, changeRequestId, page, size);
    }

    /** B 내부 조회용. HTTP 경로는 요청자 인자가 있는 메서드를 사용한다. */
    public RequestNoteListResponse getList(
            UUID projectId,
            UUID changeRequestId,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "page는 0 이상, size는 1~100이어야 합니다."
            );
        }

        findRequest(projectId, changeRequestId);

        var pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("noteCreatedAt"),
                        Sort.Order.desc("requestNoteId")
                )
        );

        var result =
                requestNoteRepository.findAllByChangeRequest_ChangeRequestId(
                        changeRequestId,
                        pageable
                );

        return new RequestNoteListResponse(
                result.getContent().stream()
                        .map(this::toResponse)
                        .toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext()
        );
    }

    private ChangeRequest findRequest(
            UUID projectId,
            UUID changeRequestId
    ) {
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        return changeRequestRepository.findActiveById(changeRequestId)
                .filter(entity -> projectId.equals(entity.getProjectId()))
                .orElseThrow(() ->
                        new BusinessException(GlobalErrorCode.NOT_FOUND));
    }

    private RequestNoteResponse toResponse(RequestNote note) {
        return new RequestNoteResponse(
                note.getRequestNoteId(),
                note.getCompanyMemberId(),
                note.getBody(),
                note.getNoteCreatedAt()
        );
    }
}