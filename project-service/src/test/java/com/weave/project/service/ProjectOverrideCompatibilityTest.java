package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import com.weave.project.dto.RateGrade;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProjectOverrideCompatibilityTest {
    private final CompanyRateCardService standards = mock(CompanyRateCardService.class);
    private final RateCardService service = new RateCardService(mock(RateCardVersionRepository.class),
            mock(RoleRateRepository.class), mock(JobRoleRepository.class), mock(ProjectAccessChecker.class), standards,
            mock(com.weave.project.facade.ProjectFacade.class), mock(EffectiveRateCardSnapshotService.class));
    private final Project project = mock(Project.class);
    private final UUID company = UUID.randomUUID();

    private WorkbookRateCardParser.ParseResult oneRow(String currency, int hours) {
        return new WorkbookRateCardParser.ParseResult(WorkbookRateCardParser.SheetStatus.READY,
                LocalDate.now(), BigDecimal.valueOf(hours), null, currency,
                List.of(new WorkbookRateCardParser.ParsedRoleRate(9, JobRoleCode.BE, "BE",
                        BigDecimal.ONE, BigDecimal.TEN, "", RateGrade.JUNIOR)), List.of(), List.of(), "hash");
    }

    @Test
    void partialOverrideNeedsStandardAndMatchingUnits() {
        when(project.getCompanyId()).thenReturn(company);
        assertThat(service.overrideCompatibilityIssue(project, oneRow("KRW", 8))).contains("회사 표준");
        when(standards.currentForCompany(company)).thenReturn(new CompanyRateCardService.Current(
                UUID.randomUUID(), 1, LocalDate.now(), BigDecimal.valueOf(8), "KRW", List.of()));
        assertThat(service.overrideCompatibilityIssue(project, oneRow("KRW", 8))).isNull();
        assertThat(service.overrideCompatibilityIssue(project, oneRow("USD", 8))).contains("통화");
        assertThat(service.overrideCompatibilityIssue(project, oneRow("KRW", 7))).contains("1MD");
    }
}
