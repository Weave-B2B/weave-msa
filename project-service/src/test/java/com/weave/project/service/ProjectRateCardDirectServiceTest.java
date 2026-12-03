package com.weave.project.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.project.entity.Project;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardVersionRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ProjectRateCardDirectServiceTest {
    private final ProjectAccessChecker access = mock(ProjectAccessChecker.class);
    private final RateCardService rates = mock(RateCardService.class);
    private final CompanyRateCardService standards = mock(CompanyRateCardService.class);
    private final RateCardVersionRepository versions = mock(RateCardVersionRepository.class);
    private final JobRoleRepository roles = mock(JobRoleRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ProjectRateCardDirectService service = new ProjectRateCardDirectService(access, rates, standards, versions, roles, jdbc);
    private final UUID projectId = UUID.randomUUID();
    private final Project project = mock(Project.class);
    private final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);

    @Test
    void previewRejectsOtherProjectPmBeforeFileIsReadOrStored() {
        when(access.getProject(projectId, member)).thenReturn(project);
        when(access.canManageProjectRates(project, member)).thenReturn(false);
        assertThatThrownBy(() -> service.preview(projectId, member, new byte[0])).isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc, versions, roles);
    }

    @Test
    void confirmRejectsChangedFileBeforePersisting() throws Exception {
        byte[] file = Files.readAllBytes(Path.of("src/test/resources/templates/impact-workbook-example.xlsx"));
        when(access.getProjectForRateChange(projectId, member)).thenReturn(project);
        var parsed = WorkbookRateCardParser.parseProjectOverride(file);
        assertThat(parsed.status()).isEqualTo(WorkbookRateCardParser.SheetStatus.READY);
        assertThatThrownBy(() -> service.confirm(projectId, member, file, "wrong", parsed.normalizedInputHash(), null, null, "op", false))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc, versions, roles);
    }
    @Test
    void confirmRejectsCompanyStandardChangedSincePreview() throws Exception {
        byte[] file = Files.readAllBytes(Path.of("src/test/resources/templates/impact-workbook-example.xlsx"));
        var parsed = WorkbookRateCardParser.parseProjectOverride(file);
        when(access.getProjectForRateChange(projectId, member)).thenReturn(project);
        when(project.getCompanyId()).thenReturn(member.companyId());
        when(standards.currentForCompany(member.companyId())).thenReturn(new CompanyRateCardService.Current(
                UUID.randomUUID(), 1, java.time.LocalDate.now(), java.math.BigDecimal.valueOf(8), "KRW", java.util.List.of()));
        assertThatThrownBy(() -> service.confirm(projectId, member, file, WorkbookRateCardParser.sha256Hex(file),
                parsed.normalizedInputHash(), null, UUID.randomUUID(), "op", false)).isInstanceOf(BusinessException.class);
        verify(roles, never()).save(any());
        verify(rates, never()).createForLockedProject(any(), any(), any());
    }
}
