package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestDetailResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeProjectGateway.FileSummary;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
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

    private final ChangeIdentityGateway commonFacade;

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestAttachmentRepository requestAttachmentRepository;
    private final ChangeProjectGateway projectFacade;

    /**
     * B파트 내부 상세 조회.
     *
     * 프로젝트 ID 일치 검사는 사용자 접근 권한 검사를 대체하지 않는다.
     * HTTP 조회는 요청자 인자가 있는 오버로드에서 G 권한을 검사한다.
     */
    public ChangeRequestDetailResponse getDetail(UUID projectId, UUID changeRequestId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        return getDetail(projectId, changeRequestId);
    }

    /** B 내부 조회용. HTTP 경로는 요청자 인자가 있는 메서드를 사용한다. */
    public ChangeRequestDetailResponse getDetail(
            UUID projectId,
            UUID changeRequestId
    ) {
        if (projectId == null || changeRequestId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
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

        var fileIds = filesBySourceId.values().stream()
                .flatMap(List::stream)
                .distinct()
                .toList();
        var fileSummaries = fileIds.isEmpty()
                ? Map.<UUID, FileSummary>of()
                : projectFacade.getFileSummaries(fileIds);

        var sourceResponses = sources.stream()
                .map(source -> new ChangeRequestDetailResponse.SourceResponse(
                        source.getRequestSourceId(),
                        source.getRequestOriginalText(),
                        source.getMailMaskingStatus(),
                        source.getMailMaskedBody(),
                        source.getSummary(),
                        source.getRequester(),
                        source.getRequestRecipient(),
                        source.getRequestChannel(),
                        source.getReceivedAt(),
                        source.getCreatedAt(),
                        source.getCreatedBy(),
                        List.copyOf(filesBySourceId.getOrDefault(
                                source.getRequestSourceId(),
                                List.of()
                        )),
                        filesBySourceId.getOrDefault(
                                source.getRequestSourceId(), List.of()
                        ).stream().map(fileId -> {
                            var file = fileSummaries.get(fileId);
                            return new ChangeRequestDetailResponse.AttachmentResponse(
                                    fileId,
                                    file == null ? null : file.fileName(),
                                    file == null ? null : file.fileSize(),
                                    file == null ? null : file.contentType()
                            );
                        }).toList()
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
                changeRequest.getAutoStartFailureReason(),
                changeRequest.getCreatedAt(),
                changeRequest.getCreatedBy(),
                sourceResponses,
                ChangeRequestListService.intakeOf(changeRequest)
        );
    }
}
