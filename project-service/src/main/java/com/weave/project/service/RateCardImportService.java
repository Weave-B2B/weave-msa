package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.S3Properties;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.RateCardCreateRequest;
import com.weave.project.dto.RateCardImportDtos.ConfirmRequest;
import com.weave.project.dto.RateCardImportDtos.ConfirmResponse;
import com.weave.project.dto.RateCardImportDtos.PreviewRequest;
import com.weave.project.dto.RateCardImportDtos.PreviewResponse;
import com.weave.project.dto.RateCardImportDtos.RoleRateDiff;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardImportHistory;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.dto.RateGrade;
import com.weave.project.service.WorkbookRateCardParser.RoleGradeKey;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.entity.enums.UploadStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardImportHistoryRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import com.weave.project.service.WorkbookRateCardParser.CellIssue;
import com.weave.project.service.WorkbookRateCardParser.ParseResult;
import com.weave.project.service.WorkbookRateCardParser.ParsedRoleRate;
import com.weave.project.service.WorkbookRateCardParser.SheetStatus;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 업로드된 IMPACT_WORKBOOK 원본에서 단가표를 추출·검증(미리보기)하고,
 * 관리자 확인 후 기존 RateCardService 공식 등록 경로와 출처 이력에 반영한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RateCardImportService {

    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final ProjectAccessChecker accessChecker;
    private final DocumentVersionRepository documentVersionRepository;
    private final JobRoleRepository jobRoleRepository;
    private final RateCardVersionRepository rateCardVersionRepository;
    private final RoleRateRepository roleRateRepository;
    private final RateCardImportHistoryRepository importHistoryRepository;
    private final RateCardService rateCardService;
    private final ObjectStorage objectStorage;
    private final S3Properties s3Properties;

    public PreviewResponse preview(UUID projectId, CurrentMember member, PreviewRequest request) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        VerifiedWorkbook workbook = loadVerifiedWorkbook(project, request.documentVersionId());
        Evaluation eval = evaluate(project, member.companyId(), workbook.parseResult());

        RateCardVersion currentVersion = findCurrent(project).orElse(null);
        RateCardResponse currentCard = currentVersion == null ? null : toResponse(currentVersion);
        RateCardVersion matchingVersion = eval.normalizedHash() == null ? null
                : findMatchingVersion(project, eval.normalizedHash()).orElse(null);

        boolean unchanged = matchingVersion != null;
        boolean scheduled = eval.parse().rateEffectiveDate() != null
                && eval.parse().rateEffectiveDate().isAfter(BusinessTime.today());
        boolean canRegister = member.hasAnyRole(CompanyRole.ADMIN);
        String permissionNotice = canRegister
                ? null
                : "단가표 공식 등록은 회사 관리자(ADMIN) 권한이 필요합니다. 일정 자료 승인은 별도로 진행할 수 있으며 단가 등록은 관리자에게 확인을 요청해 주세요.";

        String status = resolvePreviewStatus(eval, unchanged, scheduled);
        boolean registerable = eval.errors().isEmpty()
                && eval.parse().status() == SheetStatus.READY;

        List<RoleRateDiff> diffs = buildDiffs(eval, currentCard);

        return new PreviewResponse(
                workbook.version().getDocumentVersionId(),
                workbook.document().getDocumentId(),
                workbook.version().getDocumentVersionNo(),
                workbook.document().getDocumentTitle(),
                workbook.file().getOriginalFilename(),
                workbook.sha256(),
                eval.normalizedHash(),
                status,
                registerable,
                canRegister,
                permissionNotice,
                unchanged,
                scheduled,
                currentVersion == null ? null : currentVersion.getRateCardVersionId(),
                currentVersion == null ? null : currentVersion.getRateCardVersionNo(),
                currentCard,
                matchingVersion == null ? null : matchingVersion.getRateCardVersionId(),
                matchingVersion == null ? null : matchingVersion.getRateCardVersionNo(),
                eval.parse().rateEffectiveDate(),
                eval.parse().hoursPerMd(),
                eval.parse().rateCurrency(),
                diffs,
                eval.errors(),
                eval.parse().zeroRateWarnings()
        );
    }

    @Transactional
    public ConfirmResponse confirm(UUID projectId, CurrentMember member, ConfirmRequest request) {
        accessChecker.requireCompanyRole(member, CompanyRole.ADMIN);
        Project project = accessChecker.getProjectForUpdate(projectId, member);

        String operationId = request.operationId().trim();
        Optional<RateCardImportHistory> existingOp =
                importHistoryRepository.findByProjectIdAndOperationId(projectId, operationId);
        if (existingOp.isPresent()) {
            RateCardImportHistory h = existingOp.get();
            if (!h.getDocumentVersionId().equals(request.documentVersionId())
                    || !h.getSourceSha256().equalsIgnoreCase(request.sourceSha256().trim())
                    || !h.getNormalizedInputHash().equalsIgnoreCase(request.normalizedInputHash().trim())) {
                throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT,
                        "같은 operationId가 다른 단가표 등록 요청에 이미 사용되었습니다: " + operationId);
            }
            RateCardVersion version = rateCardVersionRepository.findByRateCardVersionIdAndProject(
                            h.getRateCardVersionId(), project)
                    .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND));
            return new ConfirmResponse(
                    h.getImportStatus(),
                    version.getRateCardVersionId(),
                    version.getRateCardVersionNo(),
                    version.getRateEffectiveDate(),
                    version.getHoursPerMd().stripTrailingZeros(),
                    version.getRateCurrency(),
                    h.getDocumentVersionId(),
                    h.getSourceSha256(),
                    h.getNormalizedInputHash(),
                    h.getImportHistoryId(),
                    true
            );
        }

        RateCardVersion currentVersion = findCurrent(project).orElse(null);
        UUID actualCurrentId = currentVersion == null ? null : currentVersion.getRateCardVersionId();
        if (!Objects.equals(actualCurrentId, request.expectedCurrentRateCardVersionId())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT,
                    "미리보기 이후 프로젝트의 현재 단가표가 변경되었습니다. 최신 단가표를 다시 확인해 주세요.");
        }

        VerifiedWorkbook workbook = loadVerifiedWorkbook(project, request.documentVersionId());
        if (!workbook.sha256().equalsIgnoreCase(request.sourceSha256().trim())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT,
                    "원본 파일의 해시가 미리보기 시점과 다릅니다. 다시 미리보기 후 등록해 주세요.");
        }

        Evaluation eval = evaluate(project, member.companyId(), workbook.parseResult());
        if (eval.parse().status() == SheetStatus.MISSING_SHEET) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "엑셀에 '단가표' 시트가 없어 등록할 수 없습니다.");
        }
        if (eval.parse().status() == SheetStatus.BLANK) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "단가표 시트가 비어 있습니다. 단가를 입력하거나 기존 단가표를 유지해 주세요.");
        }
        if (!eval.errors().isEmpty() || eval.normalizedHash() == null) {
            CellIssue first = eval.errors().getFirst();
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    first.cell() + ": " + first.message());
        }
        if (!eval.normalizedHash().equalsIgnoreCase(request.normalizedInputHash().trim())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT,
                    "정규화된 단가표 해시가 미리보기 시점과 다릅니다. 다시 확인해 주세요.");
        }
        if (!eval.parse().zeroRateWarnings().isEmpty() && !request.confirmZeroRates()) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "0원으로 입력된 단가가 있습니다. confirmZeroRates=true로 명시적 확인 후 등록해 주세요.");
        }

        boolean gradesBackfilled = backfillLegacyGrades(project, currentVersion, workbook, eval.parse());
        Optional<RateCardVersion> existingSame = gradesBackfilled
                ? Optional.of(currentVersion) : findMatchingVersion(project, eval.normalizedHash());
        RateCardVersion targetVersion;
        String importStatus;
        if (existingSame.isPresent()) {
            targetVersion = existingSame.get();
            importStatus = gradesBackfilled
                    ? RateCardImportHistory.STATUS_REGISTERED : RateCardImportHistory.STATUS_UNCHANGED;
        } else {
            List<RateCardCreateRequest.RoleRateRequest> roleRateRequests = eval.parse().roleRates().stream()
                    .map(r -> new RateCardCreateRequest.RoleRateRequest(
                            eval.jobRolesByCode().get(r.jobRoleCode()).getJobRoleId(),
                            r.internalRate(),
                            r.sellingRate(), r.grade()))
                    .toList();
            RateCardCreateRequest createRequest = new RateCardCreateRequest(
                    eval.parse().rateEffectiveDate(),
                    eval.parse().hoursPerMd(),
                    eval.parse().rateCurrency(),
                    roleRateRequests
            );
            targetVersion = rateCardService.createForLockedProject(project, member, createRequest);
            importStatus = targetVersion.getRateEffectiveDate().isAfter(BusinessTime.today())
                    ? RateCardImportHistory.STATUS_SCHEDULED
                    : RateCardImportHistory.STATUS_REGISTERED;
        }

        RateCardImportHistory savedHistory = importHistoryRepository.save(RateCardImportHistory.create(
                project.getProjectId(),
                member.companyId(),
                workbook.version().getDocumentVersionId(),
                workbook.sha256(),
                eval.normalizedHash(),
                targetVersion.getRateCardVersionId(),
                operationId,
                importStatus,
                member.companyMemberId()
        ));

        return new ConfirmResponse(
                importStatus,
                targetVersion.getRateCardVersionId(),
                targetVersion.getRateCardVersionNo(),
                targetVersion.getRateEffectiveDate(),
                targetVersion.getHoursPerMd().stripTrailingZeros(),
                targetVersion.getRateCurrency(),
                workbook.version().getDocumentVersionId(),
                workbook.sha256(),
                eval.normalizedHash(),
                savedHistory.getImportHistoryId(),
                false
        );
    }

    private VerifiedWorkbook loadVerifiedWorkbook(Project project, UUID documentVersionId) {
        DocumentVersion version = documentVersionRepository.findById(documentVersionId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
        Document document = version.getDocument();
        if (!document.getProject().getProjectId().equals(project.getProjectId())) {
            throw new BusinessException(ProjectErrorCode.FILE_PROJECT_MISMATCH);
        }
        if (document.getDocumentType() != DocumentType.IMPACT_WORKBOOK) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "일정·공수 자료(IMPACT_WORKBOOK) 문서 버전에서만 단가표를 읽을 수 있습니다.");
        }
        FileObject file = version.getFileObject();
        if (file == null || !file.getProject().getProjectId().equals(project.getProjectId())) {
            throw new BusinessException(ProjectErrorCode.FILE_PROJECT_MISMATCH);
        }
        if (file.getFilePurpose() != FilePurpose.IMPACT_WORKBOOK) {
            throw new BusinessException(ProjectErrorCode.FILE_PURPOSE_MISMATCH);
        }
        if (file.getUploadStatus() != UploadStatus.UPLOADED
                || version.getExtractionStatus() != ProcessingStatus.STORED) {
            throw new BusinessException(ProjectErrorCode.FILE_NOT_UPLOADED,
                    "업로드가 완료(STORED)된 원본 엑셀 파일만 단가표 추출에 사용할 수 있습니다.");
        }
        if (!XLSX_MIME.equals(file.getMimeType())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "XLSX 형식 파일만 지원합니다.");
        }
        if (file.getSizeBytes() == null || file.getSizeBytes() <= 0
                || file.getSizeBytes() > WorkbookRateCardParser.MAX_FILE_BYTES) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "엑셀 파일 크기가 허용 범위(1B~10MB)를 벗어났습니다.");
        }

        byte[] bytes = objectStorage.readObject(s3Properties.bucket(), file.getObjectKey())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_SOURCE_UNAVAILABLE,
                        "저장소에서 원본 엑셀 파일을 찾을 수 없습니다."));
        if (bytes.length != file.getSizeBytes()) {
            throw new BusinessException(ProjectErrorCode.FILE_UPLOAD_MISMATCH,
                    "저장된 엑셀 파일 크기가 등록 메타데이터와 다릅니다.");
        }
        String actualSha256 = WorkbookRateCardParser.sha256Hex(bytes);
        if (!actualSha256.equalsIgnoreCase(file.getSha256())) {
            throw new BusinessException(ProjectErrorCode.FILE_UPLOAD_MISMATCH,
                    "저장된 엑셀 파일 해시(SHA-256)가 등록 메타데이터와 다릅니다.");
        }

        ParseResult parsed = WorkbookRateCardParser.parse(bytes);
        return new VerifiedWorkbook(document, version, file, actualSha256, parsed);
    }

    private Evaluation evaluate(Project project, UUID companyId, ParseResult parse) {
        List<CellIssue> errors = new ArrayList<>(parse.errors());
        Map<JobRoleCode, JobRole> jobRolesByCode = new EnumMap<>(JobRoleCode.class);
        for (JobRole role : jobRoleRepository.findByCompanyId(companyId)) {
            jobRolesByCode.put(role.getJobRoleCode(), role);
        }

        if (parse.status() == SheetStatus.READY || parse.status() == SheetStatus.ERROR) {
            if (parse.rateCurrency() != null && !parse.rateCurrency().equals(project.getProjectCurrency())) {
                errors.add(new CellIssue("단가표!B6", "CURRENCY_MISMATCH",
                        "단가표 통화(" + parse.rateCurrency() + ")가 프로젝트 통화("
                                + project.getProjectCurrency() + ")와 다릅니다."));
            }
            for (ParsedRoleRate r : parse.roleRates()) {
                if (!jobRolesByCode.containsKey(r.jobRoleCode())) {
                    errors.add(new CellIssue("단가표!A" + r.rowNumber(), "COMPANY_JOB_ROLE_MISSING",
                            "회사에 등록되지 않은 직군 코드입니다: " + r.jobRoleCode().name()
                                    + " (먼저 회사 직무를 등록해 주세요.)"));
                }
            }
        }

        String normalizedHash = errors.isEmpty() && parse.status() == SheetStatus.READY
                ? parse.normalizedInputHash()
                : null;
        return new Evaluation(parse, List.copyOf(errors), jobRolesByCode, normalizedHash);
    }

    private Optional<RateCardVersion> findCurrent(Project project) {
        return rateCardVersionRepository
                .findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(
                        project, BusinessTime.today());
    }

    private Optional<RateCardVersion> findMatchingVersion(Project project, String normalizedHash) {
        List<RateCardVersion> versions = rateCardVersionRepository.findByProjectOrderByRateCardVersionNoDesc(project);
        for (RateCardVersion v : versions) {
            List<RoleRate> roleRates = roleRateRepository.findWithJobRoleByRateCardVersion(v);
            String candidateHash = WorkbookRateCardParser.computeNormalizedHash(v, roleRates);
            if (normalizedHash.equals(candidateHash)) {
                return Optional.of(v);
            }
        }
        return Optional.empty();
    }

    /**
     * 기존 공식 등록에 사용한 바로 그 파일이고 단가와 산정 단위가 모두 같을 때만
     * 등급 메타데이터를 보완한다. 버전과 단가 행 ID를 보존해 기존 견적의 참조를 유지한다.
     */
    private boolean backfillLegacyGrades(
            Project project, RateCardVersion current, VerifiedWorkbook workbook, ParseResult parsed
    ) {
        if (current == null
                || parsed.roleRates().size() != JobRoleCode.values().length
                || parsed.roleRates().stream().allMatch(rate -> rate.grade() == RateGrade.UNSPECIFIED)
                || !current.getRateEffectiveDate().equals(parsed.rateEffectiveDate())
                || !current.getRateCurrency().equals(parsed.rateCurrency())
                || !sameDecimal(current.getHoursPerMd(), parsed.hoursPerMd())) {
            return false;
        }
        boolean sameSource = importHistoryRepository
                .findByProjectIdAndDocumentVersionIdOrderByCreatedAtDesc(
                        project.getProjectId(), workbook.version().getDocumentVersionId())
                .stream()
                .anyMatch(history -> history.getCompanyId().equals(project.getCompanyId())
                        && history.getRateCardVersionId().equals(current.getRateCardVersionId())
                        && history.getSourceSha256().equalsIgnoreCase(workbook.sha256()));
        if (!sameSource) {
            return false;
        }

        List<RoleRate> existing = roleRateRepository.findWithJobRoleByRateCardVersion(current);
        if (existing.size() != parsed.roleRates().size()) {
            return false;
        }
        Map<JobRoleCode, ParsedRoleRate> byRole = parsed.roleRates().stream()
                .collect(Collectors.toMap(ParsedRoleRate::jobRoleCode, rate -> rate));
        for (RoleRate rate : existing) {
            ParsedRoleRate imported = byRole.get(rate.getJobRole().getJobRoleCode());
            if (imported == null || rate.getGrade() != RateGrade.UNSPECIFIED
                    || !sameDecimal(rate.getInternalRate(), imported.internalRate())
                    || !sameDecimal(rate.getSellingRate(), imported.sellingRate())) {
                return false;
            }
        }
        for (RoleRate rate : existing) {
            rate.backfillGrade(byRole.get(rate.getJobRole().getJobRoleCode()).grade());
        }
        return true;
    }

    private RateCardResponse toResponse(RateCardVersion version) {
        return RateCardResponse.of(version, roleRateRepository.findWithJobRoleByRateCardVersion(version));
    }

    private static String resolvePreviewStatus(Evaluation eval, boolean unchanged, boolean scheduled) {
        if (eval.parse().status() == SheetStatus.MISSING_SHEET) {
            return "MISSING_SHEET";
        }
        if (eval.parse().status() == SheetStatus.BLANK) {
            return "BLANK";
        }
        if (!eval.errors().isEmpty() || eval.parse().status() == SheetStatus.ERROR) {
            return "ERROR";
        }
        if (unchanged) {
            return "UNCHANGED";
        }
        if (scheduled) {
            return "SCHEDULED";
        }
        return "READY";
    }

    private static List<RoleRateDiff> buildDiffs(Evaluation eval, RateCardResponse currentCard) {
        Map<RoleGradeKey, RateCardResponse.RoleRateResponse> currentByKey = currentCard == null
                ? Map.of()
                : currentCard.roleRates().stream()
                        .collect(Collectors.toMap(r -> new RoleGradeKey(r.jobRoleCode(), r.grade()), r -> r));
        Map<RoleGradeKey, ParsedRoleRate> parsedByKey = eval.parse().roleRates().stream()
                .collect(Collectors.toMap(r -> new RoleGradeKey(r.jobRoleCode(), r.grade()), r -> r));

        List<RoleRateDiff> diffs = new ArrayList<>();
        for (JobRoleCode code : JobRoleCode.values()) {
            for (RateGrade grade : RateGrade.values()) {
                RoleGradeKey key = new RoleGradeKey(code, grade);
                ParsedRoleRate parsed = parsedByKey.get(key);
                RateCardResponse.RoleRateResponse curr = currentByKey.get(key);
                JobRole role = eval.jobRolesByCode().get(code);
                if (parsed == null && curr == null) continue;
                BigDecimal currInternal = curr == null ? null : curr.internalRate();
                BigDecimal currSelling = curr == null ? null : curr.sellingRate();
                BigDecimal impInternal = parsed == null ? null : parsed.internalRate();
                BigDecimal impSelling = parsed == null ? null : parsed.sellingRate();
                boolean changed = !sameDecimal(currInternal, impInternal) || !sameDecimal(currSelling, impSelling);
                String name = role != null ? role.getJobRoleName()
                        : (parsed != null && !parsed.displayName().isBlank() ? parsed.displayName()
                                : (curr != null ? curr.jobRoleName() : code.name()));
                diffs.add(new RoleRateDiff(code, role == null ? (curr == null ? null : curr.jobRoleId()) : role.getJobRoleId(),
                        name, currInternal, currSelling, impInternal, impSelling, changed,
                        parsed == null ? null : parsed.note(), grade));
            }
        }
        return diffs;
    }

    private static boolean sameDecimal(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }

    private record VerifiedWorkbook(
            Document document,
            DocumentVersion version,
            FileObject file,
            String sha256,
            ParseResult parseResult
    ) {
    }

    private record Evaluation(
            ParseResult parse,
            List<CellIssue> errors,
            Map<JobRoleCode, JobRole> jobRolesByCode,
            String normalizedHash
    ) {
    }
}
