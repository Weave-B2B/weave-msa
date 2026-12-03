package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.entity.JobRole;
import com.weave.project.repository.JobRoleRepository;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Company standards are immutable and independent of project documents. */
@Service
@RequiredArgsConstructor
public class CompanyRateCardService {
    private final JdbcTemplate jdbc;
    private final ProjectAccessChecker access;
    private final JobRoleRepository jobRoles;

    public record Preview(String sourceSha256, WorkbookRateCardParser.ParseResult parsed, UUID currentVersionId) {}
    public record Registered(UUID versionId, int versionNo, boolean replayed) {}
    public record Row(String roleCode, String grade, String displayName, java.math.BigDecimal internalRate, java.math.BigDecimal sellingRate) {}
    public record Current(UUID versionId, int versionNo, java.time.LocalDate effectiveDate,
                          java.math.BigDecimal hoursPerMd, String currency, List<Row> rows) {}

    @Transactional(readOnly = true)
    public Preview preview(CurrentMember member, byte[] file) {
        access.requireCompanyRole(member, CompanyRole.ADMIN);
        return new Preview(WorkbookRateCardParser.sha256Hex(file), WorkbookRateCardParser.parse(file), currentId(member.companyId()));
    }

    @Transactional
    public Registered confirm(CurrentMember member, byte[] file, String sourceSha256, String normalizedInputHash,
                              UUID expectedCurrentVersionId, String operationId, boolean confirmZeroRates) {
        access.requireCompanyRole(member, CompanyRole.ADMIN);
        if (operationId == null || operationId.isBlank() || operationId.length() > 100)
            throw invalid("operationId는 1~100자로 입력해 주세요.");
        var parsed = WorkbookRateCardParser.parse(file);
        String source = WorkbookRateCardParser.sha256Hex(file);
        if (parsed.status() != WorkbookRateCardParser.SheetStatus.READY || !parsed.errors().isEmpty())
            throw invalid("단가표 엑셀을 확인해 주세요.");
        if (!parsed.zeroRateWarnings().isEmpty() && !confirmZeroRates)
            throw invalid("0원 단가는 명시적 확인이 필요합니다.");
        if (!source.equalsIgnoreCase(sourceSha256) || !parsed.normalizedInputHash().equalsIgnoreCase(normalizedInputHash))
            throw conflict("미리보기 이후 파일이 변경되었습니다.");
        UUID company = member.companyId();
        jdbc.update("INSERT INTO company_rate_card_lock(company_id) VALUES (?) ON CONFLICT DO NOTHING", company);
        jdbc.queryForObject("SELECT company_id FROM company_rate_card_lock WHERE company_id = ? FOR UPDATE", UUID.class, company);
        var existing = jdbc.queryForList("SELECT id, version_no, source_sha256, normalized_hash FROM company_rate_card_version WHERE company_id = ? AND operation_id = ?", company, operationId.trim());
        if (!existing.isEmpty()) {
            var row = existing.get(0);
            if (!source.equals(row.get("source_sha256")) || !parsed.normalizedInputHash().equals(row.get("normalized_hash")))
                throw conflict("같은 operationId가 다른 파일에 사용되었습니다.");
            return new Registered((UUID) row.get("id"), ((Number) row.get("version_no")).intValue(), true);
        }
        if (!Objects.equals(currentId(company), expectedCurrentVersionId)) throw conflict("현재 회사 표준이 변경되었습니다.");
        int version = jdbc.queryForObject("SELECT COALESCE(MAX(version_no), 0) + 1 FROM company_rate_card_version WHERE company_id = ?", Integer.class, company);
        var existingRoles = jobRoles.findByCompanyId(company).stream()
                .map(JobRole::getJobRoleCode).collect(java.util.stream.Collectors.toSet());
        for (var row : parsed.roleRates()) {
            if (existingRoles.add(row.jobRoleCode())) {
                String name = row.displayName().isBlank() ? row.jobRoleCode().name() : row.displayName().trim();
                jobRoles.save(JobRole.create(company, row.jobRoleCode(), name.substring(0, Math.min(name.length(), 100))));
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO company_rate_card_version(id, company_id, version_no, effective_date, hours_per_md, currency, source_sha256, normalized_hash, operation_id, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", id, company, version, parsed.rateEffectiveDate(), parsed.hoursPerMd(), parsed.rateCurrency(), source, parsed.normalizedInputHash(), operationId.trim(), member.companyMemberId(), BusinessTime.now());
        for (var row : parsed.roleRates()) jdbc.update("INSERT INTO company_rate_card_row(version_id, role_code, grade, display_name, internal_rate, selling_rate) VALUES (?, ?, ?, ?, ?, ?)", id, row.jobRoleCode().name(), row.grade().name(), row.displayName().length() > 255 ? row.displayName().substring(0, 255) : row.displayName(), row.internalRate(), row.sellingRate());
        return new Registered(id, version, false);
    }

    @Transactional(readOnly = true)
    public Current current(CurrentMember member) {
        access.requireCompanyRole(member, CompanyRole.ADMIN);
        return currentForCompany(member.companyId());
    }

    public Current currentForCompany(UUID companyId) {
        var rows = jdbc.queryForList("SELECT id, version_no, effective_date, hours_per_md, currency FROM company_rate_card_version WHERE company_id = ? AND effective_date <= ? ORDER BY version_no DESC LIMIT 1", companyId, BusinessTime.today());
        if (rows.isEmpty()) return null;
        var row = rows.get(0); UUID id = (UUID) row.get("id");
        return new Current(id, ((Number) row.get("version_no")).intValue(), ((java.sql.Date) row.get("effective_date")).toLocalDate(), (java.math.BigDecimal) row.get("hours_per_md"), (String) row.get("currency"), jdbc.query("SELECT role_code, grade, display_name, internal_rate, selling_rate FROM company_rate_card_row WHERE version_id = ? ORDER BY role_code, grade", (rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getBigDecimal(5)), id));
    }
    private UUID currentId(UUID company) {
        var rows = jdbc.query("SELECT id FROM company_rate_card_version WHERE company_id = ? AND effective_date <= ? ORDER BY version_no DESC LIMIT 1", (rs, n) -> rs.getObject(1, UUID.class), company, BusinessTime.today());
        return rows.isEmpty() ? null : rows.get(0);
    }
    private static BusinessException invalid(String message) { return new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID, message); }
    private static BusinessException conflict(String message) { return new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_CONFLICT, message); }
}
