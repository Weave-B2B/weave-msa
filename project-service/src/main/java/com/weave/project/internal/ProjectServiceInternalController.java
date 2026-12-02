package com.weave.project.internal;

import com.weave.project.dto.ChunkView;
import com.weave.project.dto.FileSummary;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.AgreementBaselineCommand;
import com.weave.project.dto.BaselineCreationResult;
import java.time.LocalDate;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.internal.dto.InternalProjectDtos;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** ProjectFacade의 서비스 간 HTTP 계약. 업무 판단은 Facade에만 둔다. */
@RestController
@RequestMapping("/internal/v1/projects")
@RequiredArgsConstructor
public class ProjectServiceInternalController {
    private final ProjectFacade project;

    @PostMapping("/{projectId}/baselines/from-agreement")
    public BaselineCreationResult fromAgreement(@PathVariable UUID projectId, @RequestBody AgreementRequest body) {
        return project.createBaselineFromAgreement(new AgreementBaselineCommand(projectId, body.previousBaselineId(), body.changeAgreementId(), body.agreementDocumentVersionId(), body.baselineEffectiveDate(), body.changeReason(), body.requestedBy()));
    }
    public record AgreementRequest(UUID previousBaselineId, UUID changeAgreementId, UUID agreementDocumentVersionId, LocalDate baselineEffectiveDate, String changeReason, UUID requestedBy) {}

    // requireProject 창구 → ProjectFacade.requireProject
    @GetMapping("/{projectId}/require")
    public ResponseEntity<Void> require(@PathVariable UUID projectId) {
        project.requireProject(projectId);
        return ResponseEntity.noContent().build();
    }

    // validateJobRole 창구 → ProjectFacade.validateActualEffortJobRole
    @PostMapping("/{projectId}/job-roles/{jobRoleId}/validate")
    public ResponseEntity<Void> validateRole(@PathVariable UUID projectId, @PathVariable UUID jobRoleId) {
        project.validateActualEffortJobRole(projectId, jobRoleId);
        return ResponseEntity.noContent().build();
    }

    // validateRequestAttachments 창구 → ProjectFacade.validateRequestAttachments
    @PostMapping("/{projectId}/request-attachments/validate")
    public ResponseEntity<Void> requestFiles(@PathVariable UUID projectId, @RequestBody InternalProjectDtos.Ids body) {
        project.validateRequestAttachments(projectId, body.ids());
        return ResponseEntity.noContent().build();
    }

    // validateAgreementEvidenceFiles 창구 → ProjectFacade.validateAgreementEvidenceFiles
    @PostMapping("/{projectId}/agreement-evidence/validate")
    public ResponseEntity<Void> agreementFiles(@PathVariable UUID projectId, @RequestBody InternalProjectDtos.Ids body) {
        project.validateAgreementEvidenceFiles(projectId, body.ids());
        return ResponseEntity.noContent().build();
    }

    // validateAcceptanceEvidenceFiles 창구 → ProjectFacade.validateAcceptanceEvidenceFiles
    @PostMapping("/{projectId}/acceptance-evidence/validate")
    public ResponseEntity<Void> acceptanceFiles(@PathVariable UUID projectId, @RequestBody InternalProjectDtos.Ids body) {
        project.validateAcceptanceEvidenceFiles(projectId, body.ids());
        return ResponseEntity.noContent().build();
    }

    // validateBillingEvidenceFiles 창구 → ProjectFacade.validateBillingEvidenceFiles
    @PostMapping("/{projectId}/billing-evidence/validate")
    public ResponseEntity<Void> billingFiles(@PathVariable UUID projectId, @RequestBody InternalProjectDtos.Ids body) {
        project.validateBillingEvidenceFiles(projectId, body.ids());
        return ResponseEntity.noContent().build();
    }

    // getFileSummaries 창구 → ProjectFacade.getFileSummaries
    @PostMapping("/files/query")
    public Map<UUID, FileSummary> files(@RequestBody InternalProjectDtos.Ids body) {
        return project.getFileSummaries(body.ids());
    }

    // findCompanyId 창구 → ProjectFacade.findMembershipContext
    @GetMapping("/{projectId}/membership")
    public ResponseEntity<InternalProjectDtos.Membership> membership(@PathVariable UUID projectId) {
        return optional(project.findMembershipContext(projectId)
                .map(value -> new InternalProjectDtos.Membership(value.projectId(), value.companyId())));
    }

    // hasActiveBaseline 창구 → ProjectFacade.hasActiveBaseline
    @GetMapping("/{projectId}/baseline/active")
    public InternalProjectDtos.ActiveBaseline active(@PathVariable UUID projectId) {
        return new InternalProjectDtos.ActiveBaseline(project.hasActiveBaseline(projectId));
    }

    // getCurrentBaselineId 창구 → ProjectFacade.getCurrentBaselineId
    @GetMapping("/{projectId}/baseline/current")
    public InternalProjectDtos.CurrentBaseline current(@PathVariable UUID projectId) {
        return new InternalProjectDtos.CurrentBaseline(project.getCurrentBaselineId(projectId));
    }

    // validateAgreementReferences 창구 → ProjectFacade.validateAgreementReferences
    @PostMapping("/{projectId}/agreement-references/validate")
    public ResponseEntity<Void> references(@PathVariable UUID projectId,
            @RequestBody InternalProjectDtos.References body) {
        project.validateAgreementReferences(projectId, body.baselineId(), body.documentVersionId());
        return ResponseEntity.noContent().build();
    }

    // findRateCardById 창구 → ProjectFacade.findRateCardById
    @GetMapping("/{projectId}/rate-cards/{rateCardVersionId}")
    public ResponseEntity<RateCardResponse> rate(@PathVariable UUID projectId,
            @PathVariable UUID rateCardVersionId) {
        return optional(project.findRateCardById(projectId, rateCardVersionId));
    }

    // findCurrentRateCard 창구 → ProjectFacade.findCurrentRateCard
    @GetMapping("/{projectId}/rate-cards/current")
    public ResponseEntity<RateCardResponse> currentRate(@PathVariable UUID projectId) {
        return optional(project.findCurrentRateCard(projectId));
    }

    // findRateCardByRoleRateId 창구 → ProjectFacade.findRateCardByRoleRateId
    @GetMapping("/rate-cards/by-role-rate/{roleRateId}")
    public ResponseEntity<RateCardResponse> roleRate(@PathVariable UUID roleRateId) {
        return optional(project.findRateCardByRoleRateId(roleRateId));
    }

    // getJobRolesByProject 창구 → ProjectFacade.getJobRolesByProject
    @GetMapping("/{projectId}/job-roles")
    public List<JobRoleResponse> roles(@PathVariable UUID projectId) {
        return project.getJobRolesByProject(projectId);
    }

    // assertImpactWorkbookCurrent 창구 → ProjectFacade.assertImpactWorkbookCurrent
    @PostMapping("/{projectId}/impact-workbook/assert-current")
    public ResponseEntity<Void> assertWorkbook(@PathVariable UUID projectId,
            @RequestBody InternalProjectDtos.WorkbookRequest body) {
        project.assertImpactWorkbookCurrent(projectId, body.documentVersionId(), body.sha256());
        return ResponseEntity.noContent().build();
    }

    // findCurrentImpactWorkbook 창구 → ProjectFacade.findCurrentImpactWorkbook
    @GetMapping("/{projectId}/impact-workbook/current")
    public ResponseEntity<InternalProjectDtos.Workbook> workbook(@PathVariable UUID projectId) {
        return optional(project.findCurrentImpactWorkbook(projectId)
                .map(value -> new InternalProjectDtos.Workbook(value.documentVersionId(), value.sha256())));
    }

    // getBaselineSummary 창구 → ProjectFacade.getBaselineSummary
    @GetMapping("/baselines/{baselineId}/summary")
    public InternalProjectDtos.BaselineSummary summary(@PathVariable UUID baselineId) {
        var value = project.getBaselineSummary(baselineId);
        return new InternalProjectDtos.BaselineSummary(value.baselineId(), value.baselineEffectiveDate());
    }

    // getChunks 창구 → ProjectFacade.getChunks
    @PostMapping("/document-chunks/query")
    public Map<UUID, ChunkView> chunks(@RequestBody InternalProjectDtos.Ids body) {
        return project.getChunks(body.ids());
    }

    @PostMapping("/labels/query")
    public Map<UUID, com.weave.project.dto.ProjectLabel> labels(@RequestBody InternalProjectDtos.Ids body) {
        return project.getProjectLabels(body.ids());
    }

    @GetMapping("/{projectId}/baselines/{baselineId}/contract-references")
    public InternalProjectDtos.ContractReferences baselineContractReferences(@PathVariable UUID projectId,
            @PathVariable UUID baselineId) {
        return new InternalProjectDtos.ContractReferences(project.getBaselineContractReferences(projectId, baselineId));
    }

    @PostMapping("/rate-versions/query")
    public List<ProjectFacade.AppliedRateVersion> appliedRateVersions(@RequestBody InternalProjectDtos.RateVersions body) {
        return project.findAppliedRateVersions(body.projectId(), body.roleRateIds());
    }

    @GetMapping("/{projectId}/baselines/{baselineId}/version")
    public ResponseEntity<Integer> baselineVersion(@PathVariable UUID projectId, @PathVariable UUID baselineId) {
        return optional(project.findBaselineVersionNo(projectId, baselineId));
    }

    @GetMapping("/{projectId}/financial-context")
    public ProjectFacade.FinancialContext financialContext(@PathVariable UUID projectId) { return project.financialContext(projectId); }

    @GetMapping("/{projectId}/financial-basis")
    public ResponseEntity<com.weave.project.dto.ProjectMarginDtos.Basis> financialBasis(@PathVariable UUID projectId) {
        return optional(project.financialBasis(projectId));
    }

    // findChunk 창구 → ProjectFacade.findChunk
    @GetMapping("/document-chunks/find")
    public ResponseEntity<InternalProjectDtos.ChunkId> chunk(@RequestParam UUID documentVersionId,
            @RequestParam(required = false) String paragraphRef,
            @RequestParam(required = false) Integer pageNumber) {
        return optional(project.findChunk(documentVersionId, paragraphRef, pageNumber)
                .map(InternalProjectDtos.ChunkId::new));
    }

    private static <T> ResponseEntity<T> optional(Optional<T> value) {
        return value.map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NO_CONTENT).build());
    }
}
