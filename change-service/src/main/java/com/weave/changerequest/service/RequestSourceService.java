package com.weave.changerequest.service;

import com.weave.changerequest.dto.AddRequestSourceRequest;
import com.weave.changerequest.dto.AddRequestSourceResponse;
import com.weave.changerequest.entity.RequestAttachment;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * CR-08: 추가 원문·자료 등록.
 *
 * 추후 연동:
 * - C/D: 추가 자료 등록에 따른 재분석 필요 처리
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RequestSourceService {

    private final ChangeRequestAuditService audit;

    private final ChangeIdentityGateway commonFacade;

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestAttachmentRepository requestAttachmentRepository;
    private final Validator validator;
    private final ChangeProjectGateway projectFacade;

    @Transactional
    public AddRequestSourceResponse add(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            AddRequestSourceRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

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

        List<UUID> fileObjectIds = request.fileObjectIds() == null
                ? List.of()
                : List.copyOf(request.fileObjectIds());

        if (new HashSet<>(fileObjectIds).size() != fileObjectIds.size()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "같은 첨부 파일을 중복해서 등록할 수 없습니다."
            );
        }

        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);

        var changeRequest = changeRequestRepository.findActiveById(changeRequestId)
                .filter(entity -> projectId.equals(entity.getProjectId()))
                .orElseThrow(() ->
                        new BusinessException(GlobalErrorCode.NOT_FOUND));

        projectFacade.requireProject(projectId);
        projectFacade.validateRequestAttachments(projectId, fileObjectIds);

        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

        RequestSource source = RequestSource.create(
                changeRequest,
                request.originalText(),
                request.requester(),
                request.recipient(),
                request.channel(),
                request.receivedAt(),
                calculateSourceHash(request.originalText()),
                createdAt,
                actorMemberId
        );

        RequestSource savedSource = requestSourceRepository.save(source);

        if (!fileObjectIds.isEmpty()) {
            List<RequestAttachment> attachments = fileObjectIds.stream()
                    .map(fileObjectId ->
                            RequestAttachment.create(savedSource, fileObjectId))
                    .toList();

            requestAttachmentRepository.saveAll(attachments);
        }

        var after = audit.snapshot(request);
        after.put("changeRequestId", changeRequestId);
        after.put("requestSourceId", savedSource.getRequestSourceId());
        audit.record(projectId, actorMemberId, "REQUEST_SOURCE", savedSource.getRequestSourceId(),
                "CREATE", java.util.Map.of(), after, null, createdAt);

        return new AddRequestSourceResponse(
                changeRequestId,
                savedSource.getRequestSourceId(),
                fileObjectIds,
                savedSource.getCreatedAt()
        );
    }

    private String calculateSourceHash(String originalText) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(originalText.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(
                    "SHA-256 알고리즘을 사용할 수 없습니다.",
                    e
            );
        }
    }
}
