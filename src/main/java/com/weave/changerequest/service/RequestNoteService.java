package com.weave.changerequest.service;

import com.weave.changerequest.dto.CreateRequestNoteRequest;
import com.weave.changerequest.dto.RequestNoteListResponse;
import com.weave.changerequest.dto.RequestNoteResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestNote;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestNoteRepository;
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
 * G의 회사·프로젝트 접근 권한과 감사 기록은 추후 연동한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RequestNoteService {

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

        return toResponse(savedNote);
    }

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

        return changeRequestRepository.findById(changeRequestId)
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