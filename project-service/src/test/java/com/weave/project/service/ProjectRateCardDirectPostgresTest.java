package com.weave.project.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.projectservice.ProjectServiceApplication;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.repository.ProjectRepository;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DataJpaTest
@ContextConfiguration(classes = ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({ProjectAccessChecker.class, RateCardService.class, CompanyRateCardService.class, ProjectRateCardDirectService.class})
class ProjectRateCardDirectPostgresTest {
    @Autowired ProjectRepository projects;
    @Autowired CompanyRateCardService standards;
    @Autowired ProjectRateCardDirectService direct;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean com.weave.project.integration.ProjectIdentityGateway identity;
    @MockitoBean com.weave.project.facade.ProjectFacade facade;
    @MockitoBean EffectiveRateCardSnapshotService snapshots;

    @Test
    void storesJpaVersionBeforeJdbcForeignKeyAndRejectsConflictingStandard() throws Exception {
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("weave_ratecard_qa_20261203");
        UUID company = UUID.randomUUID();
        var admin = new CurrentMember(UUID.randomUUID(), company, UUID.randomUUID(), CompanyRole.ADMIN);
        var project = projects.saveAndFlush(Project.create(company, "Test customer", "Test project", ContractType.FIXED_PRICE,
                null, null, "KRW", admin.companyMemberId()));
        byte[] file = Files.readAllBytes(Path.of("src/test/resources/templates/impact-workbook-example.xlsx"));
        var preview = standards.preview(admin, file);
        var standard = standards.confirm(admin, file, preview.sourceSha256(), preview.parsed().normalizedInputHash(), null, "std-1", false);
        var directPreview = direct.preview(project.getProjectId(), admin, file);
        var result = direct.confirm(project.getProjectId(), admin, file, directPreview.sourceSha256(),
                directPreview.normalizedInputHash(), directPreview.currentVersionId(), directPreview.currentCompanyVersionId(), "direct-1", false);
        assertThat(jdbc.queryForObject("select count(*) from project_rate_card_direct_import where project_id = ? and rate_card_version_id = ?", Integer.class, project.getProjectId(), result.versionId())).isEqualTo(1);
        byte[] changed = changeHours(file);
        var next = standards.preview(admin, changed);
        assertThat(next.parsed().status()).isEqualTo(WorkbookRateCardParser.SheetStatus.READY);
        assertThatThrownBy(() -> standards.confirm(admin, changed, next.sourceSha256(), next.parsed().normalizedInputHash(), standard.versionId(), "std-2", false))
                .isInstanceOf(BusinessException.class).hasMessageContaining("1MD");
        assertThat(jdbc.queryForObject("select count(*) from company_rate_card_version where company_id = ?", Integer.class, company)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from rate_card_version where rate_card_version_id = ?", Integer.class, result.versionId())).isEqualTo(1);
    }

    private static byte[] changeHours(byte[] file) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(file)); var result = new ZipOutputStream(out)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                byte[] contents = zip.readAllBytes();
                if (entry.getName().equals("xl/worksheets/sheet3.xml") || entry.getName().equals("xl/worksheets/sheet6.xml")) {
                    String xml = new String(contents, StandardCharsets.UTF_8);
                    if (entry.getName().endsWith("sheet3.xml")) xml = xml.replace("<x:c r=\"B4\" s=\"6\" t=\"n\"><x:v>8</x:v></x:c>", "<x:c r=\"B4\" s=\"6\" t=\"n\"><x:v>7</x:v></x:c>");
                    else xml = xml.replace("<x:f>'인력 투입 계획'!B4</x:f><x:v>8</x:v>", "<x:f>'인력 투입 계획'!B4</x:f><x:v>7</x:v>");
                    contents = xml.getBytes(StandardCharsets.UTF_8);
                }
                result.putNextEntry(new ZipEntry(entry.getName())); result.write(contents); result.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
