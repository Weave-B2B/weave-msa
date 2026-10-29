package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestQueryService {

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestAttachmentRepository requestAttachmentRepository;

    /**
     * B파트 내부 상세 조회.
     *
     * 프로젝트 ID 일치 검사는 사용자 접근 권한 검사를 대체하지 않는다.
     * G의 회사·프로젝트 접근 권한 검증은 별도 연동해야 한다.
     */
    public ChangeRequestDetailResponse getDetail(
            UUID projectId,
            UUID changeRequestId
    ) {
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var changeRequest = changeRequestRepository.findById(changeRequestId)
                .filter(entity -> projectId.equals(entity.getProjectId()))
                .orElseThrow(() ->
                        new BusinessException(GlobalErrorCode.NOT_FOUND));

        var sources = requestSourceRepository
                .findAllByChangeRequestId(changeRequestId);

        Map<UUID, List<UUID>> filesBySourceId =
                requestAttachmentRepository
                        .findAllByChangeRequestId(changeRequestId)
                        .stream()
                        .collect(Collectors.groupingBy(
                                attachment -> attachment.getRequestSource()
                                        .getRequestSourceId(),
                                Collectors.mapping(
                                        attachment -> attachment.getFileObjectId(),
                                        Collectors.toList()
                                )
                        ));

        var sourceResponses = sources.stream()
                .map(source -> new ChangeRequestDetailResponse.SourceResponse(
                        source.getRequestSourceId(),
                        source.getRequestOriginalText(),
                        source.getRequester(),
                        source.getRequestRecipient(),
                        source.getRequestChannel(),
                        source.getReceivedAt(),
                        source.getCreatedAt(),
                        source.getCreatedBy(),
                        List.copyOf(filesBySourceId.getOrDefault(
                                source.getRequestSourceId(),
                                List.of()
                        ))
                ))
                .toList();

        UUID reviewVersionId = changeRequest.getReviewVersion() == null
                ? null
                : changeRequest.getReviewVersion().getReviewVersionId();

        return new ChangeRequestDetailResponse(
                changeRequest.getChangeRequestId(),
                changeRequest.getProjectId(),
                changeRequest.getCompanyMemberId(),
                reviewVersionId,
                changeRequest.getCrNumber(),
                changeRequest.getChangeRequestTitle(),
                changeRequest.getPriority(),
                changeRequest.getProgressStatus(),
                changeRequest.getNeedsReanalysis(),
                changeRequest.getCreatedAt(),
                changeRequest.getCreatedBy(),
                sourceResponses
        );
    }
}