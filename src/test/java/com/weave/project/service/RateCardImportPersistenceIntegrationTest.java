package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.facade.CommonFacade;
import com.weave.estimate.config.CalcPolicyProperties;
import com.weave.estimate.dto.CalculationDtos.AdjustmentsInput;
import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.LineInput;
import com.weave.estimate.service.EstimateCalculationService;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.S3Properties;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.RateCardImportDtos.ConfirmRequest;
import com.weave.project.dto.RateCardImportDtos.PreviewRequest;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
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
import com.weave.run.config.InternalRunProperties;
import com.weave.run.dto.RunDtos.CommitResultRequest;
import com.weave.run.dto.RunDtos.CreateRunRequest;
import com.weave.run.dto.RunDtos.StartAgentRequest;
import com.weave.run.dto.RunDtos.UpdateCalculationContextRequest;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunInput;
import com.weave.run.entity.RunStatus;
import com.weave.run.repository.RunInputRepository;
import com.weave.run.service.RunStateService;
import com.weave.integration.project.RootProjectChangeRequestGateway;
import com.weave.integration.project.RootProjectIdentityGateway;
import com.weave.integration.change.FacadeEstimateProjectGateway;
import com.weave.integration.change.FacadeRunAuthorizationGateway;
import com.weave.integration.change.FacadeRunProjectGateway;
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
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@Import({
        ProjectAccessChecker.class,
        RateCardService.class,
        RateCardImportService.class,
        ProjectFacade.class,
        BaselineService.class,
        EstimateCalculationService.class,
        RunStateService.class,
        FacadeEstimateProjectGateway.class,
        FacadeRunAuthorizationGateway.class,
        FacadeRunProjectGateway.class,
        RootProjectChangeRequestGateway.class,
        RootProjectIdentityGateway.class,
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
        @Bean @Primary CalcPolicyProperties calcPolicyProperties() {
            return new CalcPolicyProperties("CONFIRMED", true, new BigDecimal("0.10"),
                    "HALF_UP", new BigDecimal("0.10"), new BigDecimal("6.0"), false);
        }
        @Bean @Primary InternalRunProperties internalRunProperties() {
            return new InternalRunProperties("test-token", 1_048_576);
        }
    }

    private static final Path TEMPLATES_DIR = Path.of("project-service/src/test/resources/templates").toAbsolutePath().normalize();

    @Autowired private ProjectRepository projectRepository;
    @Autowired private JobRoleRepository jobRoleRepository;
    @Autowired private FileObjectRepository fileObjectRepository;
    @Autowired private DocumentRepository documentRepository;
    @Autowired private DocumentVersionRepository documentVersionRepository;
    @Autowired private RateCardVersionRepository rateCardVersionRepository;
    @Autowired private RateCardImportHistoryRepository importHistoryRepository;
    @Autowired private RunInputRepository runInputRepository;
    @Autowired private RateCardImportService importService;
    @Autowired private ProjectFacade projectFacade;
    @Autowired private EstimateCalculationService calculationService;
    @Autowired private RunStateService runStateService;
    @Autowired private ObjectMapper objectMapper;

    @MockitoBean private CommonFacade commonFacade;
    @MockitoBean private ObjectStorage objectStorage;
    @MockitoBean private ChangeRequestFacade changeRequestFacade;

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

    @Test
    @DisplayName("엑셀 등록 → 계산 → 단가 인상(BE 700,000→750,000, 2.5MD +125,000) → 승인 차단 → Run 컨텍스트 갱신 전체 흐름")
    void fullEndToEndRateCardImportAndRecalculationFlow() throws Exception {
        byte[] v1Bytes = exampleBytes();
        DocumentVersion docV1 = storeWorkbook(v1Bytes, "monomarket-v1.xlsx", 1);

        // 1. PM은 미리보기 가능하지만 등록 권한 없음(canRegister=false) 및 confirm 시 403 차단
        var pmPreview = importService.preview(project.getProjectId(), pm,
                new PreviewRequest(docV1.getDocumentVersionId()));
        assertThat(pmPreview.status()).isEqualTo("READY");
        assertThat(pmPreview.canRegister()).isFalse();
        assertThat(pmPreview.permissionNotice()).contains("ADMIN");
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

        // 4. v1으로 BE 2.5MD 계산 → laborPrice = 1,750,000
        var calcV1 = calculationService.calculate(new CalculationRequest(
                confirm1.rateCardVersionId().toString(), project.getProjectId().toString(),
                List.of(new LineInput("be-1", "BE", new BigDecimal("2.5"), null, null)),
                new AdjustmentsInput("CONFIRMED_NONE", null, null, null), null));
        assertThat(calcV1.pricing().laborPrice()).isEqualTo(1_750_000L);

        // v1 스냅샷은 현재 v1이 유효할 때 assertCurrent 통과
        ObjectNode v1PricingNode = (ObjectNode) objectMapper.valueToTree(calcV1.pricing());
        calcV1.snapshot().forEach((k, v) -> v1PricingNode.set(k, objectMapper.valueToTree(v)));
        calculationService.assertCurrent(v1PricingNode);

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

        // 6. v2로 BE 2.5MD 계산 → laborPrice = 1,875,000 (+125,000 증가!)
        var calcV2 = calculationService.calculate(new CalculationRequest(
                confirm2.rateCardVersionId().toString(), project.getProjectId().toString(),
                List.of(new LineInput("be-1", "BE", new BigDecimal("2.5"), null, null)),
                new AdjustmentsInput("CONFIRMED_NONE", null, null, null), null));
        assertThat(calcV2.pricing().laborPrice() - calcV1.pricing().laborPrice()).isEqualTo(125_000L);

        // 7. 새 유효 단가표 v2가 등록된 뒤에는 오래된 v1 스냅샷의 승인 검증(assertCurrent)이 차단된다!
        assertThatThrownBy(() -> calculationService.assertCurrent(v1PricingNode))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("유효 단가표가 변경되었습니다");

        // 8. 미래 적용일 단가표 등록 → SCHEDULED, 현재 유효 단가표는 여전히 v2 유지
        LocalDate futureDate = BusinessTime.today().plusDays(15);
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

        // 9. Run 최초 입력(v1) 보존 + CALCULATION_CONTEXT 리비전 갱신(v2) + Agent3 stale 처리 검증
        UUID crId = UUID.randomUUID();
        given(changeRequestFacade.getCurrentReviewItems(crId)).willReturn(
                new CurrentReviewItems(crId, project.getProjectId(), UUID.randomUUID(), List.of()));
        ObjectNode a1Input = objectMapper.createObjectNode().put("message", "쿠폰 변경");
        var runView = runStateService.create(admin.companyMemberId(),
                new CreateRunRequest(project.getProjectId(), crId, a1Input, confirm1.rateCardVersionId().toString()));
        // A1 → A2 → A3 완료 시뮬레이션
        long rev = runView.stateRevision();
        List<String> upstream = List.of();
        for (AgentType agent : List.of(AgentType.AGENT1, AgentType.AGENT2, AgentType.AGENT3)) {
            rev = runStateService.start(admin.companyMemberId(), runView.runId(),
                    new StartAgentRequest(agent, rev, "start-" + agent)).stateRevision();
            String resId = agent.wire() + "-r1";
            rev = runStateService.commit(admin.companyMemberId(), runView.runId(),
                    new CommitResultRequest(agent, rev, "commit-" + agent, resId,
                            ResultExecutionStatus.COMPLETED, upstream, objectMapper.createObjectNode(), RunStatus.RUNNING))
                    .stateRevision();
            if (agent == AgentType.AGENT1) {
                upstream = List.of(resId);
            } else if (agent == AgentType.AGENT2) {
                upstream = List.of("agent1-r1", resId);
            }
        }
        // 이전 엑셀 버전을 임의로 지정하면 컨텍스트·리비전 변경 없이 차단한다.
        long beforeContextRevision = rev;
        assertThatThrownBy(() -> runStateService.updateCalculationContext(admin.companyMemberId(), runView.runId(),
                new UpdateCalculationContextRequest(beforeContextRevision, "ctx-old-source", confirm2.rateCardVersionId().toString(),
                        docV2.getDocumentVersionId(), preview2.sourceSha256(), "오래된 원본", admin.companyMemberId())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("자료가 변경");
        assertThat(runStateService.getInputs(admin.companyMemberId(), runView.runId()).calculationContextRevision()).isNull();

        // 새 단가표 v2와 현재 승인된 최신 엑셀로 계산 컨텍스트 갱신
        var ctxReceipt = runStateService.updateCalculationContext(admin.companyMemberId(), runView.runId(),
                new UpdateCalculationContextRequest(rev, "ctx-v2", confirm2.rateCardVersionId().toString(),
                        docFuture.getDocumentVersionId(), previewFuture.sourceSha256(), "BE 단가 인상 재산정",
                        admin.companyMemberId()));
        assertThat(ctxReceipt.stateRevision()).isGreaterThan(rev);

        // getInputs()는 최신 v2를 반환하고, DB의 최초 REQUEST_INPUT(v1)은 불변 보존된다
        var latestInputs = runStateService.getInputs(admin.companyMemberId(), runView.runId());
        assertThat(latestInputs.rateCardId()).isEqualTo(confirm2.rateCardVersionId().toString());
        assertThat(latestInputs.calculationContextRevision()).isEqualTo(1);
        var originalReqInput = runInputRepository
                .findFirstByRunIdAndKindOrderByInputRevisionDesc(runView.runId(), RunInput.REQUEST_INPUT).orElseThrow();
        assertThat(originalReqInput.getPayload()).contains(confirm1.rateCardVersionId().toString());

        // Agent 1·2는 유지되고 Agent 3만 stale=true로 마킹됨
        var afterState = runStateService.get(admin.companyMemberId(), runView.runId());
        assertThat(afterState.agents().get("agent1").stale()).isFalse();
        assertThat(afterState.agents().get("agent2").stale()).isFalse();
        assertThat(afterState.agents().get("agent3").stale()).isTrue();
    }
}
