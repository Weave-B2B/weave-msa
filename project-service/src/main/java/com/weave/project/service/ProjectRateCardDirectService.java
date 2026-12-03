package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.RateCardCreateRequest;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardVersionRepository;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Rate-only upload: no project document, approval or baseline is created. */
@Service
@RequiredArgsConstructor
public class ProjectRateCardDirectService {
    private final ProjectAccessChecker access;
    private final RateCardService rates;
    private final CompanyRateCardService standards;
    private final RateCardVersionRepository versions;
    private final JobRoleRepository roles;
    private final JdbcTemplate jdbc;

    public record Preview(String sourceSha256, String normalizedInputHash, String status, boolean registerable,
                          UUID currentVersionId, UUID currentCompanyVersionId, String compatibilityIssue, WorkbookRateCardParser.ParseResult parsed) {}
    public record Result(UUID versionId, int versionNo, boolean replayed) {}

    @Transactional(readOnly = true)
    public Preview preview(UUID projectId, CurrentMember member, byte[] file) {
        Project project = access.getProject(projectId, member);
        if (!access.canManageProjectRates(project, member)) throw new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN);
        var parsed = WorkbookRateCardParser.parseProjectOverride(file);
        String issue = parsed.status() == WorkbookRateCardParser.SheetStatus.READY
                ? rates.overrideCompatibilityIssue(project, parsed) : null;
        if (parsed.rateCurrency() != null && !project.getProjectCurrency().equals(parsed.rateCurrency()))
            issue = "엑셀 단가표와 프로젝트 통화가 다릅니다.";
        var standard = standards.currentForCompany(project.getCompanyId());
        return new Preview(WorkbookRateCardParser.sha256Hex(file), parsed.normalizedInputHash(), parsed.status().name(),
                parsed.status() == WorkbookRateCardParser.SheetStatus.READY && issue == null,
                currentId(project), standard == null ? null : standard.versionId(), issue, parsed);
    }

    @Transactional
    public Result confirm(UUID projectId, CurrentMember member, byte[] file, String sourceSha256,
            String normalizedInputHash, UUID expectedCurrentVersionId, UUID expectedCompanyVersionId, String operationId, boolean confirmZeroRates) {
        Project project = access.getProjectForRateChange(projectId, member);
        if (operationId == null || operationId.isBlank() || operationId.length() > 100) throw invalid("operationId는 1~100자여야 합니다.");
        var parsed = WorkbookRateCardParser.parseProjectOverride(file);
        String hash = WorkbookRateCardParser.sha256Hex(file);
        if (parsed.status() != WorkbookRateCardParser.SheetStatus.READY) throw invalid("특약 엑셀을 확인해 주세요.");
        if (!hash.equalsIgnoreCase(sourceSha256) || !parsed.normalizedInputHash().equalsIgnoreCase(normalizedInputHash))
            throw conflict("미리보기 이후 파일이 변경되었습니다.");
        if (!parsed.zeroRateWarnings().isEmpty() && !confirmZeroRates) throw invalid("0원 단가의 명시적 확인이 필요합니다.");
        var existing = jdbc.queryForList("SELECT rate_card_version_id, source_sha256, normalized_hash FROM project_rate_card_direct_import WHERE project_id = ? AND operation_id = ?", projectId, operationId.trim());
        if (!existing.isEmpty()) {
            var row = existing.get(0);
            if (!hash.equals(row.get("source_sha256")) || !parsed.normalizedInputHash().equals(row.get("normalized_hash"))) throw conflict("operationId가 다른 파일에 사용되었습니다.");
            UUID id = (UUID) row.get("rate_card_version_id");
            var v = versions.findByRateCardVersionIdAndProject(id, project).orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND));
            return new Result(id, v.getRateCardVersionNo(), true);
        }
        if (!Objects.equals(currentId(project), expectedCurrentVersionId)) throw conflict("프로젝트 특약이 변경되었습니다. 다시 미리보기 해주세요.");
        roles.ensureCompanyLock(member.companyId());
        roles.lockCompany(member.companyId());
        var standard = standards.currentForCompany(project.getCompanyId());
        UUID companyVersionId = standard == null ? null : standard.versionId();
        if (!Objects.equals(companyVersionId, expectedCompanyVersionId)) throw conflict("회사 표준 단가표가 변경되었습니다. 다시 미리보기 해주세요.");
        Map<JobRoleCode, JobRole> byCode = new EnumMap<>(JobRoleCode.class);
        roles.findByCompanyId(member.companyId()).forEach(role -> byCode.put(role.getJobRoleCode(), role));
        for (var row : parsed.roleRates()) {
            if (!byCode.containsKey(row.jobRoleCode())) {
                String name = row.displayName().isBlank() ? row.jobRoleCode().name() : row.displayName().trim();
                byCode.put(row.jobRoleCode(), roles.save(JobRole.create(member.companyId(), row.jobRoleCode(), name.substring(0, Math.min(100, name.length())))));
            }
        }
        var request = new RateCardCreateRequest(parsed.rateEffectiveDate(), parsed.hoursPerMd(), parsed.rateCurrency(),
                parsed.roleRates().stream().map(row -> new RateCardCreateRequest.RoleRateRequest(byCode.get(row.jobRoleCode()).getJobRoleId(), row.internalRate(), row.sellingRate(), row.grade())).toList());
        var version = rates.createForLockedProject(project, member, request);
        // The following JDBC insert has an FK to the JPA-managed version.
        versions.flush();
        jdbc.update("INSERT INTO project_rate_card_direct_import(id, project_id, company_id, operation_id, source_sha256, normalized_hash, source_xlsx, rate_card_version_id, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), projectId, member.companyId(), operationId.trim(), hash, parsed.normalizedInputHash(), file, version.getRateCardVersionId(), member.companyMemberId(), BusinessTime.now());
        return new Result(version.getRateCardVersionId(), version.getRateCardVersionNo(), false);
    }

    private UUID currentId(Project project) {
        return versions.findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(project, BusinessTime.today())
                .map(v -> v.getRateCardVersionId()).orElse(null);
    }
    private static BusinessException invalid(String message) { return new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID, message); }
    private static BusinessException conflict(String message) { return new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT, message); }
}
