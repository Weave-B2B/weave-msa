package com.weave.integration.change;

import com.weave.change.integration.ChangeProjectGateway;
import com.weave.project.facade.ProjectFacade;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Primary;

/** 루트 앱의 동기 연결. 변경 처리 모듈에 프로젝트 구현을 포함하지 않는다. */
@Component
@Primary
@RequiredArgsConstructor
public class FacadeChangeProjectGateway implements ChangeProjectGateway {
    private final ProjectFacade project;

    public void requireProject(UUID id) { project.requireProject(id); }
    public void validateRequestAttachments(UUID id, Collection<UUID> files) { project.validateRequestAttachments(id, files); }
    public boolean hasActiveBaseline(UUID id) { return project.hasActiveBaseline(id); }
    public UUID getCurrentBaselineId(UUID id) { return project.getCurrentBaselineId(id); }
    public void validateAgreementEvidenceFiles(UUID id, Collection<UUID> files) { project.validateAgreementEvidenceFiles(id, files); }
    public void validateAgreementReferences(UUID id, UUID baseline, UUID version) { project.validateAgreementReferences(id, baseline, version); }

    public Optional<ProjectMembershipContext> findMembershipContext(UUID id) {
        return project.findMembershipContext(id).map(p -> new ProjectMembershipContext(p.projectId(), p.companyId()));
    }

    public Map<UUID, FileSummary> getFileSummaries(Collection<UUID> ids) {
        Map<UUID, FileSummary> result = new LinkedHashMap<>();
        project.getFileSummaries(ids).forEach((id, f) -> result.put(id,
                new FileSummary(f.fileObjectId(), f.fileName(), f.fileSize(), f.contentType())));
        return result;
    }

    public BaselineCreationResult createBaselineFromAgreement(AgreementBaselineCommand command) {
        var result = project.createBaselineFromAgreement(new com.weave.project.dto.AgreementBaselineCommand(
                command.projectId(), command.previousBaselineId(), command.changeAgreementId(),
                command.agreementDocumentVersionId(), command.baselineEffectiveDate(), command.changeReason(),
                command.requestedBy()));
        return result == null ? null : new BaselineCreationResult(result.baselineId(), result.baselineVersionNo(),
                result.previousBaselineId(), result.documentVersionId(), result.createdAt());
    }
}
