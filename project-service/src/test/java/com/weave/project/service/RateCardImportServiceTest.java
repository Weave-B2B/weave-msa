package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.S3Properties;
import com.weave.project.dto.RateCardCreateRequest;
import com.weave.project.dto.RateCardImportDtos.ConfirmRequest;
import com.weave.project.dto.RateCardImportDtos.ConfirmResponse;
import com.weave.project.dto.RateCardImportDtos.PreviewRequest;
import com.weave.project.dto.RateCardImportDtos.PreviewResponse;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardImportHistory;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.entity.enums.UploadStatus;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardImportHistoryRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class RateCardImportServiceTest {

    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Mock private ProjectAccessChecker accessChecker;
    @Mock private DocumentVersionRepository documentVersionRepository;
    @Mock private JobRoleRepository jobRoleRepository;
    @Mock private RateCardVersionRepository rateCardVersionRepository;
    @Mock private RoleRateRepository roleRateRepository;
    @Mock private RateCardImportHistoryRepository importHistoryRepository;
    @Mock private RateCardService rateCardService;
    @Mock private ObjectStorage objectStorage;

    private RateCardImportService service() {
        S3Properties s3Properties = new S3Properties(
                "weave-test-bucket", "ap-northeast-2", null, null, true, "test", "test",
                Duration.ofMinutes(15), true);
        return new RateCardImportService(
                accessChecker,
                documentVersionRepository,
                jobRoleRepository,
                rateCardVersionRepository,
                roleRateRepository,
                importHistoryRepository,
                rateCardService,
                objectStorage,
                s3Properties
        );
    }

    @Test
    @DisplayName("회사에 직군이 하나도 없어도 미리보기 시 오류가 발생하지 않고 확정 등록 시 직군이 자동 생성된다")
    void previewAndConfirmAutoCreatesMissingCompanyJobRoles() throws IOException {
        byte[] xlsxBytes = Files.readAllBytes(
                Path.of("src/test/resources/templates/impact-workbook-example.xlsx")
                        .toAbsolutePath().normalize());
        String sha256 = WorkbookRateCardParser.sha256Hex(xlsxBytes);

        UUID companyId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID documentVersionId = UUID.randomUUID();
        CurrentMember admin = new CurrentMember(
                UUID.randomUUID(), companyId, UUID.randomUUID(), CompanyRole.ADMIN);

        Project project = mock(Project.class);
        given(project.getProjectId()).willReturn(projectId);
        given(project.getProjectCurrency()).willReturn("KRW");

        FileObject file = mock(FileObject.class);
        given(file.getProject()).willReturn(project);
        given(file.getFilePurpose()).willReturn(FilePurpose.IMPACT_WORKBOOK);
        given(file.getUploadStatus()).willReturn(UploadStatus.UPLOADED);
        given(file.getMimeType()).willReturn(XLSX_MIME);
        given(file.getSizeBytes()).willReturn((long) xlsxBytes.length);
        given(file.getObjectKey()).willReturn("projects/test/rate.xlsx");
        given(file.getSha256()).willReturn(sha256);
        given(file.getOriginalFilename()).willReturn("impact-workbook-example.xlsx");

        Document document = mock(Document.class);
        given(document.getProject()).willReturn(project);
        given(document.getDocumentType()).willReturn(DocumentType.IMPACT_WORKBOOK);
        given(document.getDocumentId()).willReturn(UUID.randomUUID());
        given(document.getDocumentTitle()).willReturn("단가표");

        DocumentVersion version = mock(DocumentVersion.class);
        given(version.getDocument()).willReturn(document);
        given(version.getFileObject()).willReturn(file);
        given(version.getDocumentVersionId()).willReturn(documentVersionId);
        given(version.getDocumentVersionNo()).willReturn(1);
        given(version.getExtractionStatus()).willReturn(ProcessingStatus.STORED);

        given(accessChecker.getProject(projectId, admin)).willReturn(project);
        given(accessChecker.canManageProjectRates(project, admin)).willReturn(true);
        given(accessChecker.getProjectForRateChange(projectId, admin)).willReturn(project);
        given(documentVersionRepository.findById(documentVersionId)).willReturn(Optional.of(version));
        given(objectStorage.readObject("weave-test-bucket", "projects/test/rate.xlsx"))
                .willReturn(Optional.of(xlsxBytes));
        given(jobRoleRepository.findByCompanyId(companyId)).willReturn(List.of());
        given(rateCardVersionRepository
                .findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(
                        eq(project), any(LocalDate.class)))
                .willReturn(Optional.empty());
        given(rateCardVersionRepository.findByProjectOrderByRateCardVersionNoDesc(project))
                .willReturn(List.of());

        RateCardImportService svc = service();

        PreviewResponse preview = svc.preview(projectId, admin, new PreviewRequest(documentVersionId));
        assertThat(preview.registerable()).isTrue();
        assertThat(preview.errors()).isEmpty();
        assertThat(preview.status()).isEqualTo("READY");
        assertThat(preview.roleRates()).hasSize(5);

        given(importHistoryRepository.findByProjectIdAndOperationId(projectId, "op-auto-create"))
                .willReturn(Optional.empty());
        given(jobRoleRepository.save(any(JobRole.class))).willAnswer(invocation -> {
            JobRole saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "jobRoleId", UUID.randomUUID());
            return saved;
        });

        RateCardVersion createdVersion = mock(RateCardVersion.class);
        UUID rateCardVersionId = UUID.randomUUID();
        given(createdVersion.getRateCardVersionId()).willReturn(rateCardVersionId);
        given(createdVersion.getRateCardVersionNo()).willReturn(1);
        given(createdVersion.getRateEffectiveDate()).willReturn(LocalDate.of(2026, 9, 1));
        given(createdVersion.getHoursPerMd()).willReturn(new BigDecimal("8"));
        given(createdVersion.getRateCurrency()).willReturn("KRW");
        given(rateCardService.createForLockedProject(eq(project), eq(admin), any(RateCardCreateRequest.class)))
                .willReturn(createdVersion);
        given(importHistoryRepository.save(any(RateCardImportHistory.class))).willAnswer(invocation -> {
            RateCardImportHistory history = invocation.getArgument(0);
            ReflectionTestUtils.setField(history, "importHistoryId", UUID.randomUUID());
            return history;
        });

        ConfirmResponse confirm = svc.confirm(
                projectId,
                admin,
                new ConfirmRequest(
                        documentVersionId,
                        sha256,
                        preview.normalizedInputHash(),
                        null,
                        "op-auto-create",
                        false
                )
        );

        assertThat(confirm.rateCardVersionId()).isEqualTo(rateCardVersionId);
        assertThat(confirm.status()).isEqualTo(RateCardImportHistory.STATUS_REGISTERED);

        ArgumentCaptor<JobRole> jobRoleCaptor = ArgumentCaptor.forClass(JobRole.class);
        verify(jobRoleRepository, times(5)).save(jobRoleCaptor.capture());
        assertThat(jobRoleCaptor.getAllValues())
                .extracting(JobRole::getJobRoleCode)
                .containsExactlyInAnyOrder(
                        JobRoleCode.PM, JobRoleCode.UX, JobRoleCode.FE, JobRoleCode.BE, JobRoleCode.QA);
    }
}
