package com.weave.project.facade;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.AgreementBaselineCommand;
import com.weave.project.dto.BaselineChangeRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineCreationResult;
import com.weave.project.dto.BaselineSummary;
import com.weave.project.dto.ChunkView;
import com.weave.project.dto.FileSummary;
import com.weave.project.dto.JobRoleResponse;
import com.weave.project.dto.ProjectBillingInfo;
import com.weave.project.dto.ProjectLabel;
import com.weave.project.dto.ProjectMarginDtos;
import com.weave.project.dto.ProjectMembershipContext;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.ImpactWorkbookReference;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentChunk;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentChunkRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.ProjectRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import com.weave.project.repository.ProjectMarginBasisRepository;
import com.weave.project.service.BaselineService;
import com.weave.project.service.FileObjectService;
import com.weave.project.service.EffectiveRateCardSnapshotService;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Collection;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 project의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.project.dto 의 DTO(또는 ID)로 한다.
 * 여러 건 조회는 ID 목록으로 받아 Map으로 돌려주고, 없는 ID는 결과에서 뺀다.
 * 업무 오류는 ProjectErrorCode(HTTP 400)로 던진다.
 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectFacade {

    public RateCardResponse findRateCard(UUID rateCardId) {
        var snapshot = snapshots.find(rateCardId);
        if (snapshot.isPresent()) return snapshot.get();
        if (snapshots.isProjectOverride(rateCardId)) throw new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND, "프로젝트 특약은 합성된 단가표로 조회해야 합니다.");
        return rateCardVersionRepository.findById(rateCardId)
                .map(v -> RateCardResponse.of(v, roleRateRepository.findWithJobRoleByRateCardVersion(v)))
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND,
                        "단가표를 찾을 수 없습니다: " + rateCardId));
    }

    @Autowired
    private EffectiveRateCardSnapshotService snapshots;

    private final ProjectRepository projectRepository;
    private final FileObjectRepository fileObjectRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final DocumentChunkRepository documentChunkRepository;
    private final BaselineRepository baselineRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final JobRoleRepository jobRoleRepository;
    private final BaselineService baselineService;
    private final RateCardVersionRepository rateCardVersionRepository;
    private final RoleRateRepository roleRateRepository;
    private final ProjectMarginBasisRepository projectMarginBasisRepository;

    public Optional<ImpactWorkbookReference> findCurrentImpactWorkbook(UUID projectId) {
        var current = documentVersionRepository.findImpactWorkbooks(projectId,
                com.weave.project.entity.enums.DocumentType.IMPACT_WORKBOOK,
                com.weave.project.entity.enums.DocumentApprovalStatus.APPROVED,
                com.weave.project.entity.enums.ProcessingStatus.STORED, BusinessTime.today(),
                org.springframework.data.domain.PageRequest.of(0, 1));
        return current.isEmpty() ? Optional.empty() : Optional.of(new ImpactWorkbookReference(
                current.getFirst().getDocumentVersionId(), current.getFirst().getFileObject().getSha256()));
    }

    /** 승인 직전: 일정·공수 원본의 승인 철회·교체·적용일 변경도 오래된 산정을 무효화한다. */
    public void assertImpactWorkbookCurrent(UUID projectId, UUID sourceVersionId, String sourceHash) {
        var current = findCurrentImpactWorkbook(projectId).orElse(null);
        UUID versionId = current == null ? null : current.documentVersionId();
        String hash = current == null ? null : current.sha256();
        if (!Objects.equals(versionId, sourceVersionId) || !Objects.equals(hash, sourceHash)) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "일정·공수 자료가 변경되었습니다. 재산정 후 검토해주세요.");
        }
    }

    // ===== 프로젝트 =====

    /**
     * Returns only the identifiers required for company-membership authorization.
     * This keeps the common module independent from project entities and repositories.
     */
    public Optional<ProjectMembershipContext> findMembershipContext(UUID projectId) {
        return projectRepository.findById(projectId)
                .map(project -> new ProjectMembershipContext(
                        project.getProjectId(), project.getCompanyId()));
    }

    public Map<UUID, ProjectLabel> getProjectLabels(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return Map.of();
        return projectRepository.findAllById(projectIds).stream().collect(Collectors.toMap(Project::getProjectId,
                p -> new ProjectLabel(p.getProjectId(), p.getProjectName(), p.getCustomerName())));
    }

    public String getBaselineContractReferences(UUID projectId, UUID baselineId) {
        return baselineService.getForInternal(projectId, baselineId).documents().stream()
                .filter(doc -> doc.documentType() == com.weave.project.entity.enums.DocumentType.CONTRACT
                        && doc.judgmentRole() == com.weave.project.entity.enums.JudgmentRole.BASELINE)
                .map(doc -> doc.documentTitle() + " (" + doc.documentCode() + " v" + doc.documentVersionNo() + ")")
                .collect(Collectors.joining("\n"));
    }

    public void lockProjectForUpdate(UUID projectId) {
        projectRepository.findByProjectIdForUpdate(projectId).orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
    }

    public record FinancialContext(BigDecimal contractAmount, String currency) {}
    public FinancialContext financialContext(UUID projectId) {
        Project p = getProject(projectId);
        return new FinancialContext(p.getContractAmount(), p.getProjectCurrency());
    }

    public Optional<ProjectMarginDtos.Basis> financialBasis(UUID projectId) {
        return projectMarginBasisRepository.findFirstByProjectIdOrderByRevisionDesc(projectId)
                .filter(v -> getProject(projectId).getProjectCurrency().equals(v.getCurrency()))
                .map(v -> new ProjectMarginDtos.Basis(v.getRevision(), v.getAsOf(), v.getContractRevenue(), v.getExpectedDirectCost(), v.getIncludedAgreementIds()));
    }

    public Optional<Integer> findBaselineVersionNo(UUID projectId, UUID baselineId) {
        return baselineRepository.findById(baselineId).filter(b -> projectId.equals(b.getProject().getProjectId())).map(Baseline::getBaselineVersionNo);
    }

    public record AppliedRateVersion(UUID roleRateId, UUID versionId, Integer versionNo) {}
    public List<AppliedRateVersion> findAppliedRateVersions(UUID projectId, Collection<UUID> roleRateIds) {
        if (roleRateIds == null || roleRateIds.isEmpty()) return List.of();
        var result = new java.util.ArrayList<>(snapshots.findApplied(projectId, roleRateIds));
        result.addAll(roleRateRepository.findAppliedRates(roleRateIds, projectId).stream().map(r -> new AppliedRateVersion(
                r.getRoleRateId(), r.getRateCardVersion().getRateCardVersionId(), r.getRateCardVersion().getRateCardVersionNo())).toList());
        return result;
    }

    public void requireProject(UUID projectId) {
        if (!projectRepository.existsById(projectId)) {
            throw new BusinessException(ProjectErrorCode.NOT_FOUND);
        }
    }

    /** F: 청구 문서용 프로젝트 정보. 공급자 정보는 companyId로 G에서 조회 */
    public ProjectBillingInfo getProjectBillingInfo(UUID projectId) {
        Project project = getProject(projectId);
        return new ProjectBillingInfo(project.getProjectId(), project.getCompanyId(), project.getProjectName(),
                project.getCustomerName(), project.getProjectCurrency());
    }

    /** F: 실제 공수의 직무가 그 프로젝트 회사의 직무인지 확인 */
    public void validateActualEffortJobRole(UUID projectId, UUID jobRoleId) {
        Project project = getProject(projectId);
        if (jobRoleId == null || !jobRoleRepository.existsById(jobRoleId)) {
            throw new BusinessException(ProjectErrorCode.JOB_ROLE_NOT_FOUND);
        }
        if (!jobRoleRepository.existsByJobRoleIdAndCompanyId(jobRoleId, project.getCompanyId())) {
            throw new BusinessException(ProjectErrorCode.JOB_ROLE_NOT_IN_PROJECT);
        }
    }

    // ===== 파일 =====

    /** B: 변경 요청 첨부 (CR-01, CR-08) */
    public void validateRequestAttachments(UUID projectId, Collection<UUID> fileObjectIds) {
        validateFiles(projectId, fileObjectIds, FilePurpose.REQUEST_ATTACHMENT);
    }

    /** E: 고객 응답·승인 증빙 */
    public void validateAgreementEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        validateFiles(projectId, fileObjectIds, FilePurpose.CUSTOMER_EVIDENCE);
    }

    /** F: 검수 증빙 */
    public void validateAcceptanceEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        validateFiles(projectId, fileObjectIds, FilePurpose.ACCEPTANCE_EVIDENCE);
    }

    /** F: 청구 발행 증빙 */
    public void validateBillingEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        validateFiles(projectId, fileObjectIds, FilePurpose.BILLING_EVIDENCE);
    }

    /** @deprecated 고객 응답 증빙은 {@link #validateAgreementEvidenceFiles}를 쓴다 */
    @Deprecated
    public void validateEvidenceFiles(UUID projectId, Collection<UUID> fileObjectIds) {
        validateAgreementEvidenceFiles(projectId, fileObjectIds);
    }

    /** B: 첨부 파일명·크기·형식 (CR-04) */
    public Map<UUID, FileSummary> getFileSummaries(Collection<UUID> fileObjectIds) {
        Set<UUID> ids = nonNullIds(fileObjectIds);
        if (ids.isEmpty()) return Map.of();
        return fileObjectRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(FileObject::getFileObjectId, f -> new FileSummary(
                        f.getFileObjectId(), f.getOriginalFilename(), f.getSizeBytes(), f.getMimeType())));
    }

    /** 파일 존재 → 같은 프로젝트 → 업로드 완료 → 용도 → 형식(PDF) 순으로 확인 */
    private void validateFiles(UUID projectId, Collection<UUID> fileObjectIds, FilePurpose purpose) {
        if (fileObjectIds == null || fileObjectIds.isEmpty()) return;
        Set<UUID> ids = nonNullIds(fileObjectIds);
        if (ids.size() != fileObjectIds.stream().distinct().count()) {
            throw new BusinessException(ProjectErrorCode.FILE_NOT_FOUND);
        }
        List<FileObject> files = fileObjectRepository.findAllById(ids);
        if (files.size() != ids.size()) {
            throw new BusinessException(ProjectErrorCode.FILE_NOT_FOUND);
        }
        for (FileObject file : files) {
            if (!file.getProject().getProjectId().equals(projectId)) {
                throw new BusinessException(ProjectErrorCode.FILE_PROJECT_MISMATCH);
            }
            if (!file.isUploaded()) {
                throw new BusinessException(ProjectErrorCode.FILE_NOT_UPLOADED);
            }
            if (file.getFilePurpose() != purpose) {
                throw new BusinessException(ProjectErrorCode.FILE_PURPOSE_MISMATCH);
            }
            if (!FileObjectService.ALLOWED_MIME_TYPES.contains(file.getMimeType())) {
                throw new BusinessException(ProjectErrorCode.FILE_TYPE_NOT_ALLOWED);
            }
        }
    }

    // ===== 기준선 =====

    /** 현재(ACTIVE) 기준선이 있는지 — 예외 없이 확인 (자동 수집 #111: 기준선 전이면 원문만 저장) */
    public boolean hasActiveBaseline(UUID projectId) {
        return baselineRepository.findFirstByProjectProjectIdAndBaselineStatus(projectId, BaselineStatus.ACTIVE)
                .isPresent();
    }

    /** B: 현재(ACTIVE) 기준선 ID (CR-09). 프로젝트나 기준선이 없으면 오류 */
    public UUID getCurrentBaselineId(UUID projectId) {
        requireProject(projectId);
        return baselineRepository.findFirstByProjectProjectIdAndBaselineStatus(projectId, BaselineStatus.ACTIVE)
                .map(Baseline::getBaselineId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
    }

    /** C: 기준선 ID와 기준일 (분석 입력 baseline_as_of) */
    public BaselineSummary getBaselineSummary(UUID baselineId) {
        Baseline baseline = baselineRepository.findById(baselineId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
        return new BaselineSummary(baseline.getBaselineId(), baseline.getBaselineEffectiveDate());
    }

    /** E: 합의가 참조하는 기준선·문서 버전이 그 프로젝트 소속인지 확인 (null인 값은 확인하지 않음) */
    public void validateAgreementReferences(UUID projectId, UUID baselineId, UUID documentVersionId) {
        requireProject(projectId);
        if (baselineId != null && !baselineRepository.existsByBaselineIdAndProjectProjectId(baselineId, projectId)) {
            throw new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND);
        }
        if (documentVersionId != null && !documentVersionRepository
                .existsByDocumentVersionIdAndDocumentProjectProjectId(documentVersionId, projectId)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND);
        }
    }

    /** @deprecated 프로젝트 소속까지 확인하는 {@link #validateAgreementReferences(UUID, UUID, UUID)}를 쓴다 */
    @Deprecated
    public void validateAgreementReferences(UUID baselineId, UUID documentVersionId) {
        if (baselineId != null && !baselineRepository.existsById(baselineId)) {
            throw new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND);
        }
        if (documentVersionId != null && !documentVersionRepository.existsById(documentVersionId)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND);
        }
    }

    /**
     * E: 최종 합의 후 기준선 생성 (A-18). E의 트랜잭션에 함께 묶인다.
     * 새 기준선 = 현재 기준선 문서 + 변경합의서 문서 버전 (같은 문서의 이전 버전은 교체).
     * A는 E를 다시 조회하지 않고, 필요한 값은 모두 command로 받는다.
     */
    @Transactional
    public BaselineCreationResult createBaselineFromAgreement(AgreementBaselineCommand command) {
        if (command.changeAgreementId() == null || command.agreementDocumentVersionId() == null
                || command.requestedBy() == null
                || command.baselineEffectiveDate() == null
                || command.changeReason() == null || command.changeReason().isBlank()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "changeAgreementId, agreementDocumentVersionId, baselineEffectiveDate, changeReason, requestedBy는 필수입니다.");
        }
        Project project = getProject(command.projectId());
        project = projectRepository.findForUpdate(project.getProjectId(), project.getCompanyId())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));

        Optional<Baseline> agreementBaseline = baselineRepository.findByChangeAgreementId(command.changeAgreementId());
        if (agreementBaseline.isPresent()) {
            Baseline baseline = agreementBaseline.get();
            // change의 합의 트랜잭션이 기준선 생성 뒤 실패할 수 있어, 재시도에서는 이미 커밋된 결과를 재사용한다.
            if (!project.getProjectId().equals(baseline.getProject().getProjectId())) {
                throw new BusinessException(ProjectErrorCode.BASELINE_OUTDATED);
            }
            boolean sameDocument = baselineDocumentRepository.findWithVersionByBaseline(baseline).stream()
                    .anyMatch(row -> command.agreementDocumentVersionId().equals(
                            row.getDocumentVersion().getDocumentVersionId()));
            if (!sameDocument) {
                throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND);
            }
            UUID previousBaselineId = baselineRepository
                    .findByProjectAndBaselineVersionNo(project, baseline.getBaselineVersionNo() - 1)
                    .map(Baseline::getBaselineId)
                    .orElse(null);
            return new BaselineCreationResult(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                    previousBaselineId, command.agreementDocumentVersionId(), baseline.getCreatedAt());
        }

        UUID currentBaselineId = baselineRepository
                .findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE)
                .map(Baseline::getBaselineId)
                .orElse(null);
        if (!Objects.equals(currentBaselineId, command.previousBaselineId())) {
            throw new BusinessException(ProjectErrorCode.BASELINE_OUTDATED);
        }

        DocumentVersion agreementVersion = documentVersionRepository
                .findAllInProject(List.of(command.agreementDocumentVersionId()), project).stream()
                .findFirst()
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));

        BaselineCreateResponse created = baselineService.createWithNewVersionFromAgreement(project, agreementVersion,
                new BaselineChangeRequest(command.baselineEffectiveDate(), command.changeReason()),
                command.requestedBy());
        Baseline baseline = baselineRepository.findById(created.baselineId()).orElseThrow();
        baseline.linkChangeAgreement(command.changeAgreementId());
        return new BaselineCreationResult(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                created.previousBaselineId(), agreementVersion.getDocumentVersionId(), baseline.getCreatedAt());
    }

    // ===== 문서 청크 =====

    /** C: 청크 본문·위치와 소속 문서·기준선. 없는 ID는 결과에서 빠진다 */
    public Map<UUID, ChunkView> getChunks(Collection<UUID> documentChunkIds) {
        Set<UUID> ids = nonNullIds(documentChunkIds);
        if (ids.isEmpty()) return Map.of();
        List<DocumentChunk> chunks = documentChunkRepository.findWithDocumentByIds(ids);
        if (chunks.isEmpty()) return Map.of();

        Set<UUID> versionIds = chunks.stream()
                .map(c -> c.getDocumentVersion().getDocumentVersionId())
                .collect(Collectors.toSet());
        Map<UUID, Set<UUID>> baselineIdsByVersion = new HashMap<>();
        for (Object[] row : baselineDocumentRepository.findBaselineIdsByVersionIds(versionIds)) {
            baselineIdsByVersion.computeIfAbsent((UUID) row[0], k -> new HashSet<>()).add((UUID) row[1]);
        }

        return chunks.stream().collect(Collectors.toMap(DocumentChunk::getDocumentChunkId, c -> {
            DocumentVersion v = c.getDocumentVersion();
            Document d = v.getDocument();
            return new ChunkView(c.getDocumentChunkId(), c.getChunkText(), c.getPageNumber(), c.getParagraphRef(),
                    c.getStartOffset(), c.getEndOffset(), v.getDocumentVersionId(), v.getDocumentVersionNo(),
                    d.getDocumentId(), d.getDocumentTitle(), d.getDocumentType().name(),
                    Set.copyOf(baselineIdsByVersion.getOrDefault(v.getDocumentVersionId(), Set.of())));
        }, (a, b) -> a, HashMap::new));
    }

    /**
     * C: AI 근거의 조항·페이지로 A의 document_chunk를 찾는다.
     * 한 조항이 여러 청크면 시작 위치(페이지 → start_offset)가 가장 앞선 청크. 못 찾으면 비어 있음.
     */
    public Optional<UUID> findChunk(UUID documentVersionId, String paragraphRef, Integer pageNumber) {
        if (documentVersionId == null) return Optional.empty();
        boolean hasRef = paragraphRef != null && !paragraphRef.isBlank();
        Optional<DocumentChunk> chunk;
        if (hasRef && pageNumber != null) {
            chunk = documentChunkRepository
                    .findFirstByDocumentVersionDocumentVersionIdAndParagraphRefAndPageNumberOrderByStartOffsetAscDocumentChunkIdAsc(
                            documentVersionId, paragraphRef, pageNumber);
        } else if (hasRef) {
            chunk = documentChunkRepository
                    .findFirstByDocumentVersionDocumentVersionIdAndParagraphRefOrderByPageNumberAscStartOffsetAscDocumentChunkIdAsc(
                            documentVersionId, paragraphRef);
        } else if (pageNumber != null) {
            chunk = documentChunkRepository
                    .findFirstByDocumentVersionDocumentVersionIdAndPageNumberOrderByStartOffsetAscDocumentChunkIdAsc(
                            documentVersionId, pageNumber);
        } else {
            chunk = Optional.empty();
        }
        return chunk.map(DocumentChunk::getDocumentChunkId);
    }

    // ===== 단가표 및 직무 =====

    /** 특정 RoleRate ID가 속한 단가표 버전 조회 (스냅샷 보존용) */
    public Optional<RateCardResponse> findRateCardByRoleRateId(UUID roleRateId) {
        var snapshot = snapshots.findByRow(roleRateId);
        if (snapshot.isPresent()) return snapshot;
        return roleRateRepository.findById(roleRateId)
                .map(rr -> {
                    RateCardVersion version = rr.getRateCardVersion();
                    List<RoleRate> roleRates = roleRateRepository.findWithJobRoleByRateCardVersion(version);
                    return RateCardResponse.of(version, roleRates);
                });
    }

    /** 프로젝트의 특정 단가표 버전 조회 */
    public Optional<RateCardResponse> findRateCardById(UUID projectId, UUID rateCardVersionId) {
        Project project = getProject(projectId);
        var snapshot = snapshots.findForProject(projectId, rateCardVersionId);
        if (snapshot.isPresent()) return snapshot;
        if (snapshots.isProjectOverride(rateCardVersionId)) return Optional.empty();
        return rateCardVersionRepository.findByRateCardVersionIdAndProject(rateCardVersionId, project)
                .map(version -> {
                    List<RoleRate> roleRates = roleRateRepository.findWithJobRoleByRateCardVersion(version);
                    return RateCardResponse.of(version, roleRates);
                });
    }

    /** 프로젝트의 버전 번호별 단가표 조회 */
    public Optional<RateCardResponse> findRateCardByVersionNo(UUID projectId, Integer versionNo) {
        Project project = getProject(projectId);
        return rateCardVersionRepository.findByProjectAndRateCardVersionNo(project, versionNo)
                .map(version -> {
                    List<RoleRate> roleRates = roleRateRepository.findWithJobRoleByRateCardVersion(version);
                    return RateCardResponse.of(version, roleRates);
                });
    }

    /** 프로젝트의 현재 적용 단가표 (오늘 기준 유효 버전) */
    @Transactional(noRollbackFor = com.weave.project.exception.RateCardUnitMismatchException.class)
    public Optional<RateCardResponse> findCurrentRateCard(UUID projectId) {
        Project project = getProject(projectId);
        RateCardResponse override = rateCardVersionRepository
                .findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(project, BusinessTime.today())
                .map(version -> RateCardResponse.of(version, roleRateRepository.findWithJobRoleByRateCardVersion(version)))
                .orElse(null);
        return snapshots.current(project, override);
    }

    /** 프로젝트의 회사에 등록된 직무 목록 */
    public List<JobRoleResponse> getJobRolesByProject(UUID projectId) {
        Project project = getProject(projectId);
        return jobRoleRepository.findByCompanyId(project.getCompanyId()).stream()
                .map(JobRoleResponse::from)
                .toList();
    }

    // ===== 내부 =====

    private Project getProject(UUID projectId) {
        if (projectId == null) throw new BusinessException(ProjectErrorCode.NOT_FOUND);
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
    }

    private static Set<UUID> nonNullIds(Collection<UUID> ids) {
        if (ids == null) return Set.of();
        return ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
    }
}
