package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class CompanyRateCardServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ProjectAccessChecker access = mock(ProjectAccessChecker.class);
    private final com.weave.project.repository.JobRoleRepository jobRoles = mock(com.weave.project.repository.JobRoleRepository.class);
    private final CompanyRateCardService service = new CompanyRateCardService(jdbc, access, jobRoles);
    private final CurrentMember member = new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), CompanyRole.MEMBER);

    @Test
    void companyStandardRejectsNonAdminBeforeDatabaseAccess() {
        doThrow(new BusinessException(GlobalErrorCode.FORBIDDEN)).when(access).requireCompanyRole(member, CompanyRole.ADMIN);
        assertThatThrownBy(() -> service.preview(member, new byte[0])).isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void confirmRejectsFileDifferentFromPreviewBeforeDatabaseWrite() throws Exception {
        byte[] file = Files.readAllBytes(Path.of("src/test/resources/templates/impact-workbook-example.xlsx"));
        var parsed = WorkbookRateCardParser.parse(file);
        assertThat(parsed.status()).isEqualTo(WorkbookRateCardParser.SheetStatus.READY);
        assertThatThrownBy(() -> service.confirm(member, file, "wrong", parsed.normalizedInputHash(), null, "op", false))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }
}
