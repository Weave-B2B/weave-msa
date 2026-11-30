package com.weave.project.facade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.project.dto.AgreementBaselineCommand;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineCreationResult;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.global.exception.BusinessException;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.ProjectMarginBasisRepository;
import com.weave.project.repository.ProjectRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import com.weave.project.service.BaselineService;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class ProjectFacadeAgreementIdempotencyTest {
    @Test
    @DisplayName("같은 합의로 기준선을 다시 만들면 처음 결과를 그대로 반환한다")
    void returnsTheFirstBaselineOnRetry() {
        UUID projectId = UUID.randomUUID(), agreementId = UUID.randomUUID(), documentId = UUID.randomUUID();
        Project project = mock(Project.class);
        when(project.getProjectId()).thenReturn(projectId);
        when(project.getCompanyId()).thenReturn(UUID.randomUUID());
        DocumentVersion document = mock(DocumentVersion.class);
        when(document.getDocumentVersionId()).thenReturn(documentId);
        Baseline baseline = Baseline.createActive(project, 3, LocalDate.of(2026, 11, 30), "합의", UUID.randomUUID());
        UUID baselineId = UUID.randomUUID();
        ReflectionTestUtils.setField(baseline, "baselineId", baselineId);
        BaselineDocument row = BaselineDocument.create(baseline, document);

        ProjectRepository projects = mock(ProjectRepository.class);
        BaselineRepository baselines = mock(BaselineRepository.class);
        BaselineDocumentRepository rows = mock(BaselineDocumentRepository.class);
        DocumentVersionRepository versions = mock(DocumentVersionRepository.class);
        BaselineService baselineService = mock(BaselineService.class);
        when(projects.findById(projectId)).thenReturn(Optional.of(project));
        when(projects.findForUpdate(projectId, project.getCompanyId())).thenReturn(Optional.of(project));
        when(baselines.findByChangeAgreementId(agreementId)).thenReturn(Optional.empty(), Optional.of(baseline));
        when(baselines.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE))
                .thenReturn(Optional.empty(), Optional.of(baseline));
        when(baselines.findByProjectAndBaselineVersionNo(project, 2)).thenReturn(Optional.empty());
        when(versions.findAllInProject(anyList(), any(Project.class))).thenReturn(List.of(document));
        when(baselineService.createWithNewVersionFromAgreement(any(), any(), any(), any()))
                .thenReturn(new BaselineCreateResponse(baselineId, 3, null, 0, List.of()));
        when(baselines.findById(baselineId)).thenReturn(Optional.of(baseline));
        when(rows.findWithVersionByBaseline(baseline)).thenReturn(List.of(row));

        ProjectFacade facade = new ProjectFacade(projects, mock(FileObjectRepository.class), versions,
                mock(DocumentChunkRepository.class), baselines, rows, mock(JobRoleRepository.class), baselineService,
                mock(RateCardVersionRepository.class), mock(RoleRateRepository.class), mock(ProjectMarginBasisRepository.class));
        AgreementBaselineCommand command = new AgreementBaselineCommand(projectId, null, agreementId, documentId,
                LocalDate.of(2026, 11, 30), "합의", UUID.randomUUID());

        BaselineCreationResult first = facade.createBaselineFromAgreement(command);
        BaselineCreationResult second = facade.createBaselineFromAgreement(command);

        assertEquals(first.baselineId(), second.baselineId());
        assertEquals(first.baselineVersionNo(), second.baselineVersionNo());
        assertEquals(first.documentVersionId(), second.documentVersionId());
        assertEquals(first.createdAt(), second.createdAt());
        verify(baselineService, times(1)).createWithNewVersionFromAgreement(any(), any(), any(), any());
    }

    @Test
    @DisplayName("이미 연결된 합의가 없고 이전 기준선이 다르면 BASELINE_OUTDATED를 유지한다")
    void rejectsAnOutdatedPreviousBaseline() {
        UUID projectId = UUID.randomUUID(), agreementId = UUID.randomUUID();
        Project project = mock(Project.class);
        when(project.getProjectId()).thenReturn(projectId);
        when(project.getCompanyId()).thenReturn(UUID.randomUUID());
        Baseline current = Baseline.createActive(project, 2, LocalDate.now(), "현재", UUID.randomUUID());
        ReflectionTestUtils.setField(current, "baselineId", UUID.randomUUID());
        ProjectRepository projects = mock(ProjectRepository.class);
        BaselineRepository baselines = mock(BaselineRepository.class);
        when(projects.findById(projectId)).thenReturn(Optional.of(project));
        when(projects.findForUpdate(projectId, project.getCompanyId())).thenReturn(Optional.of(project));
        when(baselines.findByChangeAgreementId(agreementId)).thenReturn(Optional.empty());
        when(baselines.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)).thenReturn(Optional.of(current));
        ProjectFacade facade = new ProjectFacade(projects, mock(FileObjectRepository.class), mock(DocumentVersionRepository.class),
                mock(DocumentChunkRepository.class), baselines, mock(BaselineDocumentRepository.class), mock(JobRoleRepository.class),
                mock(BaselineService.class), mock(RateCardVersionRepository.class), mock(RoleRateRepository.class), mock(ProjectMarginBasisRepository.class));
        AgreementBaselineCommand command = new AgreementBaselineCommand(projectId, UUID.randomUUID(), agreementId,
                UUID.randomUUID(), LocalDate.now(), "합의", UUID.randomUUID());
        BusinessException error = assertThrows(BusinessException.class, () -> facade.createBaselineFromAgreement(command));
        assertEquals(ProjectErrorCode.BASELINE_OUTDATED, error.getErrorCode());
    }
}
