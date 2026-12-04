package com.weave.project.service;

import org.springframework.test.context.ContextConfiguration;

import com.weave.projectservice.ProjectServiceApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.S3Properties;
import com.weave.project.dto.RateCardImportDtos.ConfirmRequest;
import com.weave.project.dto.RateCardImportDtos.PreviewRequest;
import com.weave.project.dto.RateGrade;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardImportHistory;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.ProjectRepository;
import com.weave.project.repository.RateCardImportHistoryRepository;
import com.weave.project.repository.RateCardVersionRepository;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@DataJpaTest
@ContextConfiguration(classes = ProjectServiceApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({
        ProjectAccessChecker.class,
        RateCardService.class,
        CompanyRateCardService.class,
        EffectiveRateCardSnapshotService.class,
        RateCardImportService.class,
        RateCardService.class,
        ProjectFacade.class,
        BaselineService.class,
        RateCardImportPersistenceIntegrationTest.Config.class
})
class RateCardImportPersistenceIntegrationTest {

    @TestConfiguration
    static class Config {
        @Bean @Primary S3Properties s3Properties() {
            return new S3Properties("weave-test-bucket", "ap-northeast-2", null, null, true, "", "",
                    Duration.ofMinutes(15), false);
        }
        @Bean @Primary Clock clock() { return Clock.systemUTC(); }
        @Bean @Primary ObjectMapper objectMapper() { return new ObjectMapper(); }
    }

    private static final Path TEMPLATES_DIR = Path.of("src/test/resources/templates").toAbsolutePath().normalize();

    @Autowired private ProjectRepository projectRepository;
    @Autowired private JobRoleRepository jobRoleRepository;
    @Autowired private FileObjectRepository fileObjectRepository;
    @Autowired private DocumentRepository documentRepository;
    @Autowired private DocumentVersionRepository documentVersionRepository;
    @Autowired private RateCardVersionRepository rateCardVersionRepository;
    @Autowired private RateCardImportHistoryRepository importHistoryRepository;
    @Autowired private RateCardImportService importService;
    @Autowired private RateCardService rateCardService;
    @Autowired private ProjectFacade projectFacade;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private com.weave.project.integration.ProjectIdentityGateway projectIdentityGateway;
    @MockitoBean private ObjectStorage objectStorage;
    @MockitoBean private com.weave.project.integration.ProjectChangeRequestGateway projectChangeRequestGateway;

    private UUID companyId;
    private CurrentMember admin;
    private CurrentMember pm;
    private Project project;

    @BeforeEach
    void setUp() {
        companyId = UUID.randomUUID();
        admin = new CurrentMember(UUID.randomUUID(), companyId, UUID.randomUUID(), CompanyRole.ADMIN);
        pm = new CurrentMember(UUID.randomUUID(), companyId, UUID.randomUUID(), CompanyRole.PM);
        project = projectRepository.saveAndFlush(Project.create(
                companyId, "모노마켓 테스트", "모노마켓", ContractType.FIXED_PRICE,
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 11, 24), "KRW", admin.companyMemberId()));
        for (JobRoleCode code : JobRoleCode.values()) {
            jobRoleRepository.save(JobRole.create(companyId, code, code.name() + " 직군"));
        }
        jobRoleRepository.flush();
    }

    private DocumentVersion storeWorkbook(byte[] bytes, String filename, int versionNo) {
        String sha256 = WorkbookRateCardParser.sha256Hex(bytes);
        String key = "projects/" + project.getProjectId() + "/impact/" + UUID.randomUUID() + ".xlsx";
        FileObject file = FileObject.createPending(companyId, project, key, filename,
                FileObjectService.XLSX_MIME, bytes.length, sha256, FilePurpose.IMPACT_WORKBOOK,
                admin.companyMemberId());
        file.markUploaded();
        fileObjectRepository.saveAndFlush(file);
        Document doc = documentRepository.saveAndFlush(Document.create(
                project, "일정공수자료-" + versionNo, DocumentType.IMPACT_WORKBOOK,
                "IMP-" + versionNo, admin.companyMemberId()));
        DocumentVersion ver = documentVersionRepository.saveAndFlush(DocumentVersion.create(
                doc, file, versionNo, DocumentApprovalStatus.APPROVED, null, admin.companyMemberId()));
        given(objectStorage.readObject(eq("weave-test-bucket"), eq(key))).willReturn(Optional.of(bytes));
        return ver;
    }

    private static byte[] exampleBytes() throws IOException {
        return Files.readAllBytes(TEMPLATES_DIR.resolve("impact-workbook-example.xlsx"));
    }

    private static byte[] replaceInEntry(byte[] xlsx, String entryName, String target, String replacement)
            throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), zis.readAllBytes());
            }
        }
        String xml = new String(entries.get(entryName), StandardCharsets.UTF_8);
        assertThat(xml).contains(target);
        entries.put(entryName, xml.replace(target, replacement).getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /* Grade selection is covered by change-service; this project test only verifies import persistence. */
    @Test
    void importsAndPersistsTwoGradesOfTheSameRoleAndPricesEach() throws IOException {
        String sheet = "xl/worksheets/sheet6.xml";
        byte[] withJunior = replaceInEntry(exampleBytes(), sheet, "<x:c r=\"E12\" s=\"111\" />",
                """
                <x:c r="E12" t="str"><x:v>초급 · 백엔드</x:v></x:c>""");
        byte[] gradedWorkbook = replaceInEntry(withJunior, sheet,
                """
                <x:row r="14"><x:c r="A14" s="106" /><x:c r="B14" s="106" /><x:c r="C14" s="106" /><x:c r="D14" s="106" /><x:c r="E14" s="106" /></x:row>""",
                """
                <x:row r="14"><x:c r="A14" t="str"><x:v>BE</x:v></x:c>
                <x:c r="C14" t="n"><x:v>800000</x:v></x:c>
                <x:c r="D14" t="n"><x:v>1100000</x:v></x:c>
                <x:c r="E14" t="str"><x:v>시니어 · 백엔드</x:v></x:c></x:row>""");
        var document = storeWorkbook(gradedWorkbook, "graded-rates.xlsx", 1);
        var preview = importService.preview(project.getProjectId(), admin, new PreviewRequest(document.getDocumentVersionId()));
        assertThat(preview.status()).isEqualTo("READY");
        var confirmed = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(document.getDocumentVersionId(), preview.sourceSha256(),
                        preview.normalizedInputHash(), null, "graded-rates", false));
        var repeated = importService.preview(project.getProjectId(), admin, new PreviewRequest(document.getDocumentVersionId()));
        assertThat(repeated.matchingRateCardVersionId()).isEqualTo(confirmed.rateCardVersionId());
        assertThat(repeated.status()).isEqualTo("UNCHANGED");

        var rates = projectFacade.findRateCardById(project.getProjectId(), confirmed.rateCardVersionId()).orElseThrow()
                .roleRates().stream().filter(r -> r.jobRoleCode() == JobRoleCode.BE).toList();
        assertThat(rates).extracting(rate -> rate.grade()).containsExactly(RateGrade.JUNIOR, RateGrade.SENIOR);
    }

    @Test
    void createsNewVersionForGradesWithoutChangingHistoricalRateIds() throws IOException {
        byte[] workbook = replaceInEntry(exampleBytes(), "xl/worksheets/sheet6.xml", "<x:c r=\"E12\" s=\"111\" />",
                "<x:c r=\"E12\" t=\"str\"><x:v>전원 초급 · 백엔드</x:v></x:c>");
        var document = storeWorkbook(workbook, "previously-registered.xlsx", 1);
        var parsed = WorkbookRateCardParser.parse(workbook);
        var companyRoles = jobRoleRepository.findByCompanyId(companyId);
        var legacy = rateCardService.create(project.getProjectId(), admin,
                new com.weave.project.dto.RateCardCreateRequest(parsed.rateEffectiveDate(), parsed.hoursPerMd(),
                        parsed.rateCurrency(), parsed.roleRates().stream().map(rate ->
                        new com.weave.project.dto.RateCardCreateRequest.RoleRateRequest(
                                companyRoles.stream().filter(role -> role.getJobRoleCode() == rate.jobRoleCode())
                                        .findFirst().orElseThrow().getJobRoleId(), rate.internalRate(), rate.sellingRate()))
                        .toList()));
        String sha = WorkbookRateCardParser.sha256Hex(workbook);
        importHistoryRepository.saveAndFlush(RateCardImportHistory.create(
                project.getProjectId(), companyId, document.getDocumentVersionId(), sha, sha,
                legacy.rateCardVersionId(), "legacy-original", RateCardImportHistory.STATUS_REGISTERED,
                admin.companyMemberId()));
        var before = projectFacade.findCurrentRateCard(project.getProjectId()).orElseThrow();
        var preview = importService.preview(project.getProjectId(), admin,
                new PreviewRequest(document.getDocumentVersionId()));
        var confirmation = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(document.getDocumentVersionId(), preview.sourceSha256(),
                        preview.normalizedInputHash(), legacy.rateCardVersionId(), "refresh-grades", false));
        assertThat(confirmation.rateCardVersionId()).isNotEqualTo(legacy.rateCardVersionId());
        var historic = projectFacade.findRateCardById(project.getProjectId(), legacy.rateCardVersionId()).orElseThrow();
        assertThat(historic.roleRates()).isEqualTo(before.roleRates());
        var after = projectFacade.findCurrentRateCard(project.getProjectId()).orElseThrow();
        assertThat(after.roleRates()).extracting(rate -> rate.roleRateId())
                .doesNotContainAnyElementsOf(before.roleRates().stream().map(rate -> rate.roleRateId()).toList());
        assertThat(after.roleRates()).extracting(rate -> List.of(rate.internalRate(), rate.sellingRate()))
                .containsExactlyElementsOf(before.roleRates().stream()
                        .map(rate -> List.of(rate.internalRate(), rate.sellingRate())).toList());
        assertThat(after.roleRates()).filteredOn(rate -> rate.jobRoleCode() == JobRoleCode.BE)
                .extracting(rate -> rate.grade()).containsExactly(RateGrade.JUNIOR);
        // 계산과 rateId 복원 검증은 change-service의 등급별 계산 테스트가 담당한다.
    }


    @Test
    @DisplayName("엑셀 등록 → 계산 → 단가 인상(BE 700,000→750,000, 2.5MD +125,000) → 승인 차단 → Run 컨텍스트 갱신 전체 흐름")
    void fullEndToEndRateCardImportAndRecalculationFlow() throws Exception {
        byte[] v1Bytes = exampleBytes();
        DocumentVersion docV1 = storeWorkbook(v1Bytes, "monomarket-v1.xlsx", 1);

        // 1. 해당 프로젝트의 PM이 아닌 구성원은 미리볼 수 있지만 등록할 수 없다.
        var pmPreview = importService.preview(project.getProjectId(), pm,
                new PreviewRequest(docV1.getDocumentVersionId()));
        assertThat(pmPreview.status()).isEqualTo("READY");
        assertThat(pmPreview.canRegister()).isFalse();
        assertThat(pmPreview.permissionNotice()).contains("회사 관리자", "해당 프로젝트 PM");
        assertThatThrownBy(() -> importService.confirm(project.getProjectId(), pm,
                new ConfirmRequest(docV1.getDocumentVersionId(), pmPreview.sourceSha256(),
                        pmPreview.normalizedInputHash(), null, "op-pm-1", false)))
                .isInstanceOf(BusinessException.class);

        // 2. ADMIN 확인 등록 → v1 생성 및 이력 저장
        var preview1 = importService.preview(project.getProjectId(), admin,
                new PreviewRequest(docV1.getDocumentVersionId()));
        assertThat(preview1.canRegister()).isTrue();
        assertThat(preview1.currentRateCardVersionId()).isNull();

        var confirm1 = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docV1.getDocumentVersionId(), preview1.sourceSha256(),
                        preview1.normalizedInputHash(), null, "op-v1", false));
        assertThat(confirm1.status()).isEqualTo("REGISTERED");
        assertThat(confirm1.rateCardVersionNo()).isEqualTo(1);
        assertThat(confirm1.replayed()).isFalse();

        // 같은 operationId 재전송 → 멱등 replay, 버전 증가 없음
        var replay1 = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docV1.getDocumentVersionId(), preview1.sourceSha256(),
                        preview1.normalizedInputHash(), null, "op-v1", false));
        assertThat(replay1.replayed()).isTrue();
        assertThat(replay1.rateCardVersionId()).isEqualTo(confirm1.rateCardVersionId());

        // 3. WBS 진행률만 바꾼 엑셀 재업로드 → 단가 동일(UNCHANGED), 새 버전 만들지 않고 기존 v1 연결
        byte[] wbsOnlyChanged = replaceInEntry(v1Bytes, "xl/worksheets/sheet2.xml", "<x:v>0.9</x:v>", "<x:v>0.95</x:v>");
        DocumentVersion docWbs2 = storeWorkbook(wbsOnlyChanged, "monomarket-week2.xlsx", 2);
        var previewSame = importService.preview(project.getProjectId(), admin,
                new PreviewRequest(docWbs2.getDocumentVersionId()));
        assertThat(previewSame.status()).isEqualTo("UNCHANGED");
        assertThat(previewSame.unchanged()).isTrue();
        var confirmSame = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docWbs2.getDocumentVersionId(), previewSame.sourceSha256(),
                        previewSame.normalizedInputHash(), confirm1.rateCardVersionId(), "op-same", false));
        assertThat(confirmSame.status()).isEqualTo("UNCHANGED");
        assertThat(confirmSame.rateCardVersionId()).isEqualTo(confirm1.rateCardVersionId());
        assertThat(rateCardVersionRepository.findByProjectOrderByRateCardVersionNoDesc(project)).hasSize(1);
        assertThat(importHistoryRepository.findByProjectIdAndNormalizedInputHashOrderByCreatedAtDesc(
                project.getProjectId(), preview1.normalizedInputHash())).hasSize(2);

        // v1 단가: BE 700,000 (계산 서비스 테스트의 계약 값)
        assertThat(preview1.roleRates().stream().filter(r -> r.jobRoleCode() == JobRoleCode.BE)
                .findFirst().orElseThrow().importedSellingRate()).isEqualByComparingTo("700000");

        // 5. BE 판매 단가 700,000 → 750,000 변경 엑셀 업로드 및 등록 → v2 생성
        byte[] v2Bytes = replaceInEntry(v1Bytes, "xl/worksheets/sheet6.xml", "<x:v>700000</x:v>", "<x:v>750000</x:v>");
        DocumentVersion docV2 = storeWorkbook(v2Bytes, "monomarket-v2.xlsx", 3);
        var preview2 = importService.preview(project.getProjectId(), admin,
                new PreviewRequest(docV2.getDocumentVersionId()));
        assertThat(preview2.status()).isEqualTo("READY");
        assertThat(preview2.roleRates().stream().filter(r -> r.jobRoleCode() == JobRoleCode.BE).findFirst().orElseThrow().changed())
                .isTrue();

        // 낙관적 동시성: 틀린 expectedCurrentRateCardVersionId로 confirm 시도 시 409 CONFLICT
        assertThatThrownBy(() -> importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docV2.getDocumentVersionId(), preview2.sourceSha256(),
                        preview2.normalizedInputHash(), UUID.randomUUID(), "op-conflict", false)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT);

        var confirm2 = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docV2.getDocumentVersionId(), preview2.sourceSha256(),
                        preview2.normalizedInputHash(), confirm1.rateCardVersionId(), "op-v2", false));
        assertThat(confirm2.status()).isEqualTo("REGISTERED");
        assertThat(confirm2.rateCardVersionNo()).isEqualTo(2);

        // v2 단가: BE 750,000 (계산 서비스 테스트가 사용할 동일 값)
        assertThat(preview2.roleRates().stream().filter(r -> r.jobRoleCode() == JobRoleCode.BE)
                .findFirst().orElseThrow().importedSellingRate()).isEqualByComparingTo("750000");

        // 6. 미래 적용일 단가표 등록 → SCHEDULED, 현재 유효 단가표는 여전히 v2 유지
        LocalDate futureDate = com.weave.global.util.BusinessTime.today().plusDays(15);
        byte[] futureBytes = replaceInEntry(v2Bytes, "xl/worksheets/sheet6.xml",
                "<x:v>46266</x:v>", "<x:v>" + futureDate + "</x:v>");
        // t="n"을 t="str"로 바꿔 ISO 날짜로 전달
        futureBytes = replaceInEntry(futureBytes, "xl/worksheets/sheet6.xml",
                "r=\"B4\" s=\"112\" t=\"n\"", "r=\"B4\" s=\"112\" t=\"str\"");
        DocumentVersion docFuture = storeWorkbook(futureBytes, "monomarket-future.xlsx", 4);
        var previewFuture = importService.preview(project.getProjectId(), admin,
                new PreviewRequest(docFuture.getDocumentVersionId()));
        assertThat(previewFuture.status()).isEqualTo("SCHEDULED");
        assertThat(previewFuture.scheduled()).isTrue();
        var confirmFuture = importService.confirm(project.getProjectId(), admin,
                new ConfirmRequest(docFuture.getDocumentVersionId(), previewFuture.sourceSha256(),
                        previewFuture.normalizedInputHash(), confirm2.rateCardVersionId(), "op-future", false));
        assertThat(confirmFuture.status()).isEqualTo("SCHEDULED");
        assertThat(projectFacade.findCurrentRateCard(project.getProjectId()).orElseThrow().rateCardVersionId())
                .isEqualTo(confirm2.rateCardVersionId());

    }

    @Test
    @DisplayName("해당 프로젝트 PM은 단가표를 미리보고 등록할 수 있다")
    void projectPmCanPreviewAndRegister() throws Exception {
        given(projectIdentityGateway.getProjectRole(project.getProjectId(), pm.companyMemberId()))
                .willReturn(Optional.of(com.weave.project.integration.ProjectIdentityGateway.ProjectRole.PM));
        DocumentVersion workbook = storeWorkbook(exampleBytes(), "project-pm.xlsx", 1);

        var preview = importService.preview(project.getProjectId(), pm,
                new PreviewRequest(workbook.getDocumentVersionId()));
        assertThat(preview.canRegister()).isTrue();
        assertThat(preview.permissionNotice()).isNull();

        var result = importService.confirm(project.getProjectId(), pm,
                new ConfirmRequest(workbook.getDocumentVersionId(), preview.sourceSha256(),
                        preview.normalizedInputHash(), null, "op-project-pm", false));
        assertThat(result.status()).isEqualTo("REGISTERED");
        assertThat(rateCardVersionRepository.findByProjectOrderByRateCardVersionNoDesc(project)).hasSize(1);
    }
}
