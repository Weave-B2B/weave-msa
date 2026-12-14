package com.weave.project.service;

import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.global.util.BusinessTime;
import com.weave.project.dto.CurrentRateCardResponse;
import com.weave.project.facade.ProjectFacade;
import com.weave.project.dto.RateCardCreateRequest;
import com.weave.project.dto.RateCardCreateResponse;
import com.weave.project.dto.RateCardResponse;
import com.weave.project.dto.RateCardSummaryResponse;
import com.weave.project.entity.JobRole;
import com.weave.project.entity.Project;
import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import com.weave.project.entity.enums.JobRoleCode;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.JobRoleRepository;
import com.weave.project.repository.RateCardVersionRepository;
import com.weave.project.repository.RoleRateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A. 단가표 (A-30 ~ A-33) — 프로젝트별 버전 관리, 단가는 1MD 기준
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RateCardService {

    private final RateCardVersionRepository rateCardVersionRepository;
    private final RoleRateRepository roleRateRepository;
    private final JobRoleRepository jobRoleRepository;
    private final ProjectAccessChecker accessChecker;
    private final CompanyRateCardService companyRateCardService;
    private final ProjectFacade projectFacade;
    private final EffectiveRateCardSnapshotService snapshots;

    /** A-33 새 단가표 버전 등록 (회사 역할 ADMIN) */
    @Transactional
    public RateCardCreateResponse create(UUID projectId, CurrentMember member, RateCardCreateRequest request) {
        Project project = accessChecker.getProjectForRateChange(projectId, member);
        RateCardVersion version = createForLockedProject(project, member, request);
        return new RateCardCreateResponse(version.getRateCardVersionId(), version.getRateCardVersionNo());
    }

    /** 이미 잠긴 프로젝트에 공식 단가표 버전을 생성한다(직접 등록·엑셀 확인 등록 공용). */
    RateCardVersion createForLockedProject(Project project, CurrentMember member, RateCardCreateRequest request) {
        List<UUID> jobRoleIds = request.roleRates().stream().map(RateCardCreateRequest.RoleRateRequest::jobRoleId).distinct().toList();
        if (request.roleRates().stream().map(rate -> List.of(rate.jobRoleId(), rate.grade())).distinct().count()
                != request.roleRates().size()) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_ROLE_DUPLICATED, "같은 직군과 등급의 단가가 중복되었습니다.");
        }
        if (!"KRW".equals(request.rateCurrency())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID, "현재 산정은 KRW 통화만 지원합니다.");
        }
        if (!request.rateCurrency().equals(project.getProjectCurrency())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_CURRENCY_MISMATCH);
        }
        Map<UUID, JobRole> jobRoles = jobRoleRepository.findByCompanyIdAndJobRoleIdIn(member.companyId(), jobRoleIds)
                .stream().collect(Collectors.toMap(JobRole::getJobRoleId, Function.identity()));
        if (jobRoles.size() != jobRoleIds.size()) {
            throw new BusinessException(ProjectErrorCode.JOB_ROLE_NOT_FOUND);
        }

        jobRoleRepository.ensureCompanyLock(project.getCompanyId());
        jobRoleRepository.lockCompany(project.getCompanyId());
        var standard = companyRateCardService.currentForCompany(project.getCompanyId());
        var suppliedRoles = jobRoles.values().stream().map(JobRole::getJobRoleCode).collect(Collectors.toSet());
        if (standard == null && !suppliedRoles.containsAll(JobRoleCode.requiredRoles())) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "부분 특약을 등록하려면 현재 유효한 회사 표준 단가표가 필요합니다.");
        }
        if (standard != null && (!standard.currency().equals(request.rateCurrency())
                || standard.hoursPerMd().compareTo(request.hoursPerMd()) != 0)) {
            throw new BusinessException(ProjectErrorCode.RATE_CARD_IMPORT_INVALID,
                    "회사 표준과 프로젝트 특약의 통화 또는 1MD 기준 시간이 다릅니다.");
        }

        int versionNo = rateCardVersionRepository.findMaxVersionNo(project) + 1;
        RateCardVersion version = rateCardVersionRepository.save(RateCardVersion.create(project, versionNo,
                request.hoursPerMd(), request.rateCurrency(), request.rateEffectiveDate(), member.companyMemberId(), standard != null));
        roleRateRepository.saveAll(request.roleRates().stream()
                .map(r -> RoleRate.create(version, jobRoles.get(r.jobRoleId()), r.internalRate(), r.sellingRate(), r.grade()))
                .toList());
        return version;
    }

    String overrideCompatibilityIssue(Project project, WorkbookRateCardParser.ParseResult parsed) {
        var standard = companyRateCardService.currentForCompany(project.getCompanyId());
        var suppliedRoles = parsed.roleRates().stream().map(WorkbookRateCardParser.ParsedRoleRate::jobRoleCode).collect(Collectors.toSet());
        if (standard == null && !suppliedRoles.containsAll(JobRoleCode.requiredRoles()))
            return "부분 특약을 등록하려면 현재 유효한 회사 표준 단가표가 필요합니다.";
        if (standard != null && (!standard.currency().equals(parsed.rateCurrency())
                || standard.hoursPerMd().compareTo(parsed.hoursPerMd()) != 0))
            return "회사 표준과 프로젝트 특약의 통화 또는 1MD 기준 시간이 다릅니다.";
        return null;
    }

    /** A-30 현재 단가표 (프로젝트 멤버) */
    @Transactional
    public CurrentRateCardResponse getCurrent(UUID projectId, CurrentMember member) {
        accessChecker.getProjectAsMember(projectId, member);
        return new CurrentRateCardResponse(projectFacade.findCurrentRateCard(projectId).orElse(null));
    }

    /** A-31 단가표 버전 목록 (프로젝트 멤버) — 버전 번호 내림차순 */
    public PageResponse<RateCardSummaryResponse> list(UUID projectId, CurrentMember member, int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Page<RateCardVersion> versions = rateCardVersionRepository.findByProject(project,
                PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "rateCardVersionNo")));
        UUID currentId = findCurrent(project).map(RateCardVersion::getRateCardVersionId).orElse(null);

        Map<UUID, Long> roleCounts = versions.isEmpty() ? Map.of()
                : roleRateRepository.countByRateCardVersions(versions.getContent()).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
        List<RateCardSummaryResponse> content = versions.getContent().stream()
                .map(v -> RateCardSummaryResponse.of(v, roleCounts.getOrDefault(v.getRateCardVersionId(), 0L),
                        v.getRateCardVersionId().equals(currentId)))
                .toList();
        return PageResponse.of(versions, content);
    }

    /** A-32 단가표 상세 (프로젝트 멤버) */
    public RateCardResponse get(UUID projectId, UUID rateCardVersionId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        var snapshot = snapshots.findForProject(projectId, rateCardVersionId);
        if (snapshot.isPresent()) return snapshot.get();
        RateCardVersion version = rateCardVersionRepository.findByRateCardVersionIdAndProject(rateCardVersionId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.RATE_CARD_NOT_FOUND));
        return toResponse(version);
    }

    /** 현재 = 적용일이 오늘(한국 날짜) 이전(포함)인 것 중 버전 번호가 가장 큰 것 */
    private Optional<RateCardVersion> findCurrent(Project project) {
        return rateCardVersionRepository
                .findFirstByProjectAndRateEffectiveDateLessThanEqualOrderByRateCardVersionNoDesc(project, BusinessTime.today());
    }

    private RateCardResponse toResponse(RateCardVersion version) {
        List<RoleRate> roleRates = roleRateRepository.findWithJobRoleByRateCardVersion(version);
        return RateCardResponse.of(version, roleRates);
    }
}
