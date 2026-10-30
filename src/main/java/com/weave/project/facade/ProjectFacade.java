package com.weave.project.facade;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.ProjectRepository;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * A파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 project의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.project.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class ProjectFacade {

    private final ProjectRepository projectRepository;
    private final FileObjectRepository fileObjectRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final BaselineRepository baselineRepository;

    /**
     * Returns only the identifiers required for company-membership authorization.
     * This keeps the common module independent from project entities and repositories.
     */
    public Optional<ProjectMembershipContext> findMembershipContext(UUID projectId) {
        return projectRepository.findById(projectId)
                .map(project -> new ProjectMembershipContext(
                        project.getProjectId(), project.getCompanyId()));
    }

    public void requireProject(UUID projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new BusinessException(GlobalErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다.");
        }
    }

    public void validateEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        if (fileObjectIds == null || fileObjectIds.isEmpty()) return;
        if (fileObjectRepository.countByProjectProjectIdAndFileObjectIdIn(projectId, fileObjectIds)
                != fileObjectIds.size()) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN,
                    "현재 프로젝트에 속하지 않는 증빙 파일이 있습니다.");
        }
    }

    public void validateAgreementReferences(UUID baselineId, UUID documentVersionId) {
        if (baselineId != null && !baselineRepository.existsById(baselineId))
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "기준선을 찾을 수 없습니다.");
        if (documentVersionId != null && !documentVersionRepository.existsById(documentVersionId))
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "문서 버전을 찾을 수 없습니다.");
    }
}
