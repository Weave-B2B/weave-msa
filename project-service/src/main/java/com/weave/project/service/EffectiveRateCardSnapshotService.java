package com.weave.project.service;

import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.dto.RateGrade;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.exception.RateCardUnitMismatchException;
import com.weave.project.repository.JobRoleRepository;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.OffsetDateTime;
import java.util.Collection;
import com.weave.project.facade.ProjectFacade.AppliedRateVersion;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Persists a distinct immutable card for each company standard and project override pair. */
@Service
@RequiredArgsConstructor
public class EffectiveRateCardSnapshotService {
    private final JdbcTemplate jdbc;
    private final JobRoleRepository roles;

    @Transactional(noRollbackFor = RateCardUnitMismatchException.class)
    public Optional<RateCardResponse> current(Project project, RateCardResponse override) {
        var standards = jdbc.queryForList("SELECT * FROM company_rate_card_version WHERE company_id = ? AND effective_date <= ? ORDER BY version_no DESC LIMIT 1", project.getCompanyId(), BusinessTime.today());
        if (standards.isEmpty()) return Optional.ofNullable(override);
        var standard = standards.get(0);
        UUID companyVersion = (UUID) standard.get("id");
        UUID projectVersion = override == null ? null : override.rateCardVersionId();
        BigDecimal hours = (BigDecimal) standard.get("hours_per_md");
        String currency = (String) standard.get("currency");
        if (!currency.equals(project.getProjectCurrency())) {
            throw new RateCardUnitMismatchException(ProjectErrorCode.RATE_CARD_CURRENCY_MISMATCH, "회사 표준과 프로젝트의 통화가 다릅니다.");
        }
        if (override != null && (hours.compareTo(override.hoursPerMd()) != 0 || !currency.equals(override.rateCurrency()))) {
            throw new RateCardUnitMismatchException(ProjectErrorCode.RATE_CARD_UNIT_MISMATCH, "회사 표준과 프로젝트 특약의 통화 또는 1MD 시간이 다릅니다.");
        }
        Map<JobRoleCode, com.weave.project.entity.JobRole> jobRoles = roles.findByCompanyId(project.getCompanyId()).stream()
                .collect(Collectors.toMap(com.weave.project.entity.JobRole::getJobRoleCode, r -> r));
        List<RoleRateResponse> standardRows = jdbc.query("SELECT role_code, grade, display_name, internal_rate, selling_rate FROM company_rate_card_row WHERE version_id = ?", (rs, n) -> {
            JobRoleCode code = JobRoleCode.valueOf(rs.getString(1));
            var role = jobRoles.get(code);
            if (role == null) throw new BusinessException(ProjectErrorCode.JOB_ROLE_NOT_FOUND, "회사 표준의 직군이 프로젝트 회사에 없습니다: " + code);
            return new RoleRateResponse(null, role.getJobRoleId(), code, rs.getString(3), rs.getBigDecimal(4), rs.getBigDecimal(5), RateGrade.valueOf(rs.getString(2)));
        }, companyVersion);
        var merged = EffectiveRateRows.merge(standardRows, override == null ? List.of() : override.roleRates());
        UUID proposed = UUID.randomUUID();
        int inserted = jdbc.update("INSERT INTO effective_rate_card_snapshot(id, project_id, company_version_id, project_version_id, version_no, effective_date, hours_per_md, currency, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", proposed, project.getProjectId(), companyVersion, projectVersion, ((Number) standard.get("version_no")).intValue(), standard.get("effective_date"), hours, currency, BusinessTime.now(), standard.get("created_by"));
        if (inserted == 1) {
            for (var row : merged) {
                var rate = row.rate();
                jdbc.update("INSERT INTO effective_rate_card_row(id, snapshot_id, job_role_id, role_code, grade, display_name, internal_rate, selling_rate, source) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), proposed, rate.jobRoleId(), rate.jobRoleCode().name(), rate.grade().name(), rate.jobRoleName(), rate.internalRate(), rate.sellingRate(), row.source().name());
            }
            return find(proposed);
        }
        UUID id = jdbc.queryForObject("SELECT id FROM effective_rate_card_snapshot WHERE project_id = ? AND company_version_id = ? AND project_version_id IS NOT DISTINCT FROM ?", UUID.class, project.getProjectId(), companyVersion, projectVersion);
        return find(id);
    }

    @Transactional(readOnly = true)
    public Optional<RateCardResponse> find(UUID id) {
        var cards = jdbc.queryForList("SELECT * FROM effective_rate_card_snapshot WHERE id = ?", id);
        if (cards.isEmpty()) return Optional.empty();
        var card = cards.get(0);
        List<RoleRateResponse> rows = jdbc.query("SELECT id, job_role_id, role_code, display_name, internal_rate, selling_rate, grade FROM effective_rate_card_row WHERE snapshot_id = ? ORDER BY role_code, grade", (rs, n) -> new RoleRateResponse(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), JobRoleCode.valueOf(rs.getString(3)), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6), RateGrade.valueOf(rs.getString(7))), id);
        return Optional.of(new RateCardResponse(id, ((Number) card.get("version_no")).intValue(), ((Date) card.get("effective_date")).toLocalDate(), (BigDecimal) card.get("hours_per_md"), (String) card.get("currency"), rows, ((java.sql.Timestamp) card.get("created_at")).toInstant().atOffset(java.time.ZoneOffset.UTC), (UUID) card.get("created_by")));
    }

    public boolean isProjectOverride(UUID id) {
        return Boolean.TRUE.equals(jdbc.query("SELECT is_project_override FROM rate_card_version WHERE rate_card_version_id = ?", rs -> rs.next() && rs.getBoolean(1), id));
    }
    public List<AppliedRateVersion> findApplied(UUID projectId, Collection<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        var args = new java.util.ArrayList<Object>();
        args.add(projectId);
        args.addAll(ids);
        return jdbc.query("SELECT r.id, s.id, s.version_no FROM effective_rate_card_row r JOIN effective_rate_card_snapshot s ON s.id = r.snapshot_id WHERE s.project_id = ? AND r.id IN (" + placeholders + ")", (rs, n) -> new AppliedRateVersion(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3)), args.toArray());
    }
    public Optional<RateCardResponse> findByRow(UUID id) {
        var ids = jdbc.query("SELECT snapshot_id FROM effective_rate_card_row WHERE id = ?", (rs, n) -> rs.getObject(1, UUID.class), id);
        return ids.isEmpty() ? Optional.empty() : find(ids.get(0));
    }
    public Optional<RateCardResponse> findForProject(UUID projectId, UUID id) {
        var ids = jdbc.query("SELECT id FROM effective_rate_card_snapshot WHERE project_id = ? AND id = ?", (rs, n) -> rs.getObject(1, UUID.class), projectId, id);
        return ids.isEmpty() ? Optional.empty() : find(id);
    }
}
