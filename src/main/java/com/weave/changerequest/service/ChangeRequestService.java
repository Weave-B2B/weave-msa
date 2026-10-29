package com.weave.changerequest.service;

import com.weave.changerequest.dto.CreateChangeRequestRequest;
import com.weave.changerequest.dto.CreateChangeRequestResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.RequestAttachment;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestAttachmentRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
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

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestService {

    private final ChangeRequestRepository changeRequestRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final RequestAttachmentRepository requestAttachmentRepository;
    private final Validator validator;

    /**
     * B파트 내부 저장 로직.
     *
     * 현재 단계에서는 다음 연동이 없으므로 Controller에 연결하지 않는다.
     * - A: 프로젝트 존재 여부, 파일 소속 및 업로드 완료 검증
     * - G: 인증, 등록 권한, 담당자 배정 검증, 감사 기록
     *
     * actorMemberId와 initialProgressStatus는 서버에서 결정해야 한다.
     */
    @Transactional
    public CreateChangeRequestResponse create(
            UUID projectId,
            UUID actorMemberId,
            String initialProgressStatus,
            CreateChangeRequestRequest request
    ) {
        validateInput(projectId, actorMemberId, request);
        validateInitialStatus(initialProgressStatus);

        List<UUID> fileObjectIds = request.fileObjectIds() == null
                ? List.of()
                : List.copyOf(request.fileObjectIds());

        if (new HashSet<>(fileObjectIds).size() != fileObjectIds.size()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "같은 첨부 파일을 중복해서 등록할 수 없습니다."
            );
        }

        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

        ChangeRequest changeRequest = ChangeRequest.create(
                projectId,
                request.assigneeMemberId(),
                "CR-" + UUID.randomUUID(),
                request.title(),
                request.priority(),
                initialProgressStatus,
                createdAt,
                actorMemberId
        );

        ChangeRequest savedRequest =
                changeRequestRepository.save(changeRequest);

        RequestSource requestSource = RequestSource.create(
                savedRequest,
                request.originalText(),
                request.requester(),
                request.recipient(),
                request.channel(),
                request.receivedAt(),
                calculateSourceHash(request.originalText()),
                createdAt,
                actorMemberId
        );

        RequestSource savedSource =
                requestSourceRepository.save(requestSource);

        List<RequestAttachment> attachments = fileObjectIds.stream()
                .map(fileObjectId ->
                        RequestAttachment.create(savedSource, fileObjectId))
                .toList();

        if (!attachments.isEmpty()) {
            requestAttachmentRepository.saveAll(attachments);
        }

        return new CreateChangeRequestResponse(
                savedRequest.getChangeRequestId(),
                savedRequest.getCrNumber(),
                savedSource.getRequestSourceId(),
                savedRequest.getProgressStatus(),
                savedRequest.getCreatedAt()
        );
    }

    private void validateInput(
            UUID projectId,
            UUID actorMemberId,
            CreateChangeRequestRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        if (projectId == null || request == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var violations = validator.validate(request);

        if (!violations.isEmpty()) {
            var violation = violations.iterator().next();

            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    violation.getPropertyPath() + ": " + violation.getMessage()
            );
        }
    }

    private void validateInitialStatus(String initialProgressStatus) {
        if (initialProgressStatus == null
                || initialProgressStatus.isBlank()
                || initialProgressStatus.length() > 30) {
            throw new IllegalStateException(
                    "초기 상태가 올바르지 않습니다."
            );
        }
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