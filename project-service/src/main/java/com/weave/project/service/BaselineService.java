package com.weave.project.service;

import com.weave.project.integration.ProjectChangeRequestGateway;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.util.BusinessTime;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineChangeRequest;
import com.weave.project.dto.BaselineChangedEvent;
import com.weave.project.dto.BaselineCreateRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineDetailResponse;
import com.weave.project.dto.BaselineDetailResponse.BaselineDocumentResponse;
import com.weave.project.dto.BaselineDocumentInput;
import com.weave.project.dto.BaselineSummaryResponse;
import com.weave.project.dto.CurrentBaselineResponse;
import com.weave.project.dto.CurrentBaselineResponse.ExcludedDocument;
import com.weave.project.dto.ReanalysisTargetResponse;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.DocumentRoleDisplay;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A. 기준선 (A-15 ~ A-19) — M-03 "현재 판단에 사용한 문서 버전을 명시하고 기준선 변경 이력을 기록".
 *
 * <ul>
 *   <li>기준선은 만든 뒤 내용을 바꾸지 않는다. 기준 수정하기(문서 재선택)·문서 추가·판단 역할 변경·문서 빼기는
 *       모두 새 기준선(#N → #N+1)을 만들고, 이전 ACTIVE는 SUPERSEDED가 된다. 변경 요청이 본 기준선의 문서가 그대로 남는다.</li>
 *   <li>새 기준선마다 BaselineChangedEvent를 발행한다 (B가 진행 중 CR을 재분석 필요로 표시).</li>
 *   <li>기준 종료: 지우지 않고 ENDED. 다음에 문서를 넣으면 새 기준선이 시작된다.</li>
 * </ul>
 * 초안(DRAFT) 버전도 기준선에 넣을 수 있고 화면에는 "검토 중"으로 보인다.
 * 단, 요청에 confirmBaselineDocuments=true를 주면 (문서·기준선 최종 화면, #125) 판단 근거(BASELINE)로 넣는 버전을
 * 확정본(APPROVED)으로 처리하고, 회의·보고·참고(OTHER) 문서는 참고용만 허용한다. AI는 BASELINE+APPROVED만 판정 기준으로 쓴다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BaselineService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(BaselineService.class);

    /** 문서 유형 우선순위(CHANGE_ORDER → … → OTHER), 같은 유형은 제목순 */
    private static final Comparator<Document> DOCUMENT_ORDER =
            Comparator.comparing(Document::getDocumentType).thenComparing(Document::getDocumentTitle);

    private final BaselineRepository baselineRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final ProjectRepository projectRepository;
    private final ProjectAccessChecker accessChecker;
    private final ProjectChangeRequestGateway changeRequestFacade;
    private final ApplicationEventPublisher eventPublisher;

    // ===== 새 기준선 =====

    /** A-18 새 기준선 생성 — 새로운 기준 생성 / 기준 수정하기 (이 프로젝트의 PM) */
    @Transactional
    public BaselineCreateResponse create(UUID projectId, CurrentMember member, BaselineCreateRequest request) {
        Project project = request.confirms()
                ? accessChecker.getProjectForBaselineChange(projectId, member, true)
                : accessChecker.getProjectAsPmForUpdate(projectId, member);
        // 두 탭·두 사람이 동시에 바꿀 때 앞선 변경을 덮지 않게: 화면이 본 현재 기준선과 지금 현재 기준선이 다르면 거절 (프로젝트 잠금 안에서 확인)
        if (request.expectedCurrentBaselineId() != null) {
            UUID now = findActive(project).map(Baseline::getBaselineId).orElse(null);
            if (!request.expectedCurrentBaselineId().equals(now)) {
                throw new BusinessException(ProjectErrorCode.BASELINE_OUTDATED);
            }
        }
        Set<UUID> carried = findActive(project).map(current -> baselineDocumentRepository.findWithVersionByBaseline(current).stream()
                .map(bd -> bd.getDocumentVersion().getDocumentVersionId()).collect(Collectors.toSet())).orElse(Set.of());
        requireReadyForNewDocuments(project, request.resolvedDocuments(), carried);
        if (request.confirms()) {
            confirmBaselineVersions(project, request.resolvedDocuments());
        }
        BaselineCreateResponse created = createBaseline(project, request.resolvedDocuments(),
                request.baselineEffectiveDate(), request.changeReason(), member.companyMemberId());
        if (request.changeAgreementId() != null) {
            baselineRepository.findById(created.baselineId()).orElseThrow()
                    .linkChangeAgreement(request.changeAgreementId());
        }
        return created;
    }

    /**
     * 현재 기준선 문서(판단 역할 유지) + 새 버전으로 새 기준선. 같은 문서의 이전 버전은 새 버전으로 바뀐다.
     * E 합의 후 기준선 생성(ProjectFacade)에서 쓴다. 호출하는 쪽에서 프로젝트를 잠근 상태여야 한다.
     */
    @Transactional
    public BaselineCreateResponse createWithNewVersion(Project project, DocumentVersion newVersion,
                                                       BaselineChangeRequest change, UUID createdBy) {
        return createWithNewVersion(project, newVersion, JudgmentRole.BASELINE, change.baselineEffectiveDate(),
                change.changeReason(), createdBy);
    }

    /** A-12·A-13 기준선 변경 옵션. 호출하는 쪽에서 프로젝트를 잠근 상태여야 한다 */
    @Transactional
    public BaselineCreateResponse createWithNewVersion(Project project, DocumentVersion newVersion, JudgmentRole role,
                                                       LocalDate effectiveDate, String changeReason, UUID createdBy) {
        requireReady(List.of(newVersion));
        UUID documentId = newVersion.getDocument().getDocumentId();
        List<BaselineDocumentInput> inputs = new ArrayList<>();
        findActive(project).ifPresent(current -> baselineDocumentRepository.findWithVersionByBaseline(current).stream()
                .filter(bd -> !bd.getDocumentVersion().getDocument().getDocumentId().equals(documentId))
                .forEach(bd -> inputs.add(new BaselineDocumentInput(bd.getDocumentVersion().getDocumentVersionId(),
                        bd.getJudgmentRole()))));
        inputs.add(new BaselineDocumentInput(newVersion.getDocumentVersionId(), role));
        return createBaseline(project, inputs, effectiveDate, changeReason, createdBy);
    }

    @Transactional
    public BaselineCreateResponse createWithNewVersionFromAgreement(Project project, DocumentVersion version,
            BaselineChangeRequest change, UUID createdBy) {
        requireReady(List.of(version));
        UUID documentId = version.getDocument().getDocumentId();
        List<BaselineDocumentInput> inputs = new ArrayList<>();
        findActive(project).ifPresent(current -> baselineDocumentRepository.findWithVersionByBaseline(current).stream()
                .filter(bd -> !bd.getDocumentVersion().getDocument().getDocumentId().equals(documentId))
                .forEach(bd -> inputs.add(new BaselineDocumentInput(bd.getDocumentVersion().getDocumentVersionId(), bd.getJudgmentRole()))));
        inputs.add(new BaselineDocumentInput(version.getDocumentVersionId(), JudgmentRole.BASELINE));
        return createBaseline(project, inputs, change.baselineEffectiveDate(), change.changeReason(), createdBy, true);
    }

    // ===== 현재 기준선에서 바꾸기 (모두 새 기준선 #N+1로 기록) =====

    /** 현재 기준에 문서 추가 — "현재 버전에 적용" / "선택 문서 추가" (이 프로젝트의 PM). 같은 문서의 이전 버전은 바뀐다 */
    @Transactional
    public BaselineCreateResponse addDocuments(UUID projectId, UUID baselineId, CurrentMember member,
                                               List<BaselineDocumentInput> documents, LocalDate effectiveDate,
                                               String changeReason) {
        return addDocuments(projectId, baselineId, member, documents, effectiveDate, changeReason, false);
    }

    /** confirm=true면 추가하는 판단 근거 문서 버전을 확정본으로 처리한다 (#125) */
    @Transactional
    public BaselineCreateResponse addDocuments(UUID projectId, UUID baselineId, CurrentMember member,
                                               List<BaselineDocumentInput> documents, LocalDate effectiveDate,
                                               String changeReason, boolean confirm) {
        // 확정 모드: 판단 근거를 넣으면 PM·관리자, 참고용만 넣으면 프로젝트 멤버도 가능 (#125)
        Project project = confirm
                ? accessChecker.getProjectForBaselineChange(projectId, member,
                        documents.stream().anyMatch(d -> d.roleOrDefault() == JudgmentRole.BASELINE))
                : accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline current = getCurrentBaseline(project, baselineId);
        requireReadyForNewDocuments(project, documents, Set.of());
        if (confirm) {
            confirmBaselineVersions(project, documents);
        }
        Set<UUID> addedDocumentIds = resolveVersions(project, documents).stream()
                .map(v -> v.getDocument().getDocumentId()).collect(Collectors.toSet());
        List<BaselineDocumentInput> inputs = new ArrayList<>();
        for (BaselineDocument bd : baselineDocumentRepository.findWithVersionByBaseline(current)) {
            if (!addedDocumentIds.contains(bd.getDocumentVersion().getDocument().getDocumentId())) {
                inputs.add(new BaselineDocumentInput(bd.getDocumentVersion().getDocumentVersionId(), bd.getJudgmentRole()));
            }
        }
        inputs.addAll(documents);
        return createBaseline(project, inputs, effectiveDate != null ? effectiveDate : current.getBaselineEffectiveDate(),
                reasonOr(changeReason, "문서 추가"), member.companyMemberId());
    }

    /** "판단 역할 변경" — 그 문서만 역할을 바꾼 새 기준선 (이 프로젝트의 PM) */
    @Transactional
    public BaselineCreateResponse changeDocumentRole(UUID projectId, UUID baselineId, UUID documentVersionId,
                                                     CurrentMember member, JudgmentRole role, String changeReason) {
        return changeDocumentRole(projectId, baselineId, documentVersionId, member, role, changeReason, false);
    }

    /** confirm=true면 판단 근거로 바꿀 때 그 버전을 확정본으로 처리한다 (#125) */
    @Transactional
    public BaselineCreateResponse changeDocumentRole(UUID projectId, UUID baselineId, UUID documentVersionId,
                                                     CurrentMember member, JudgmentRole role, String changeReason,
                                                     boolean confirm) {
        // 판단 역할 변경은 AI 판정 기준을 바꾸므로 확정 모드에서도 PM·관리자만 (#125)
        Project project = confirm
                ? accessChecker.getProjectForBaselineChange(projectId, member, true)
                : accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline current = getCurrentBaseline(project, baselineId);
        List<BaselineDocumentInput> inputs = currentInputs(current);
        requireIncluded(inputs, documentVersionId);
        if (confirm) {
            confirmBaselineVersions(project, List.of(new BaselineDocumentInput(documentVersionId, role)));
        }
        List<BaselineDocumentInput> changed = inputs.stream()
                .map(in -> in.documentVersionId().equals(documentVersionId)
                        ? new BaselineDocumentInput(documentVersionId, role) : in)
                .toList();
        return createBaseline(project, changed, current.getBaselineEffectiveDate(),
                reasonOr(changeReason, "판단 역할 변경"), member.companyMemberId());
    }

    /** "문서 삭제" — 그 문서를 뺀 새 기준선 (이 프로젝트의 PM). 마지막 문서는 뺄 수 없다 (기준 종료를 쓴다) */
    @Transactional
    public BaselineCreateResponse removeDocument(UUID projectId, UUID baselineId, UUID documentVersionId,
                                                 CurrentMember member, String changeReason) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline current = getCurrentBaseline(project, baselineId);
        List<BaselineDocumentInput> inputs = currentInputs(current);
        requireIncluded(inputs, documentVersionId);
        List<BaselineDocumentInput> remaining = inputs.stream()
                .filter(in -> !in.documentVersionId().equals(documentVersionId)).toList();
        return createBaseline(project, remaining, current.getBaselineEffectiveDate(),
                reasonOr(changeReason, "기준 문서 제외"), member.companyMemberId());
    }

    /** "기준 종료/삭제" — 지우지 않고 ENDED (이 프로젝트의 PM). 다음에 문서를 넣으면 새 기준선이 시작된다 */
    @Transactional
    public BaselineDetailResponse end(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline baseline = getCurrentBaseline(project, baselineId);
        baseline.end(member.companyMemberId());
        return toDetail(project, baseline);
    }

    // ===== 조회 =====

    /** A-15 현재 기준선 (프로젝트 멤버) */
    public CurrentBaselineResponse getCurrent(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        BaselineDetailResponse current = findActive(project).map(b -> toDetail(project, b)).orElse(null);
        Set<UUID> includedDocumentIds = current == null ? Set.of()
                : current.documents().stream().map(BaselineDocumentResponse::documentId).collect(Collectors.toSet());
        List<Document> excluded = documentRepository.findByProjectAndDeletedAtIsNull(project).stream()
                .filter(d -> !includedDocumentIds.contains(d.getDocumentId()))
                .sorted(DOCUMENT_ORDER)
                .toList();
        Map<UUID, DocumentVersion> latest = excluded.isEmpty() ? Map.of()
                : documentVersionRepository.findLatestByDocuments(excluded).stream()
                .collect(Collectors.toMap(v -> v.getDocument().getDocumentId(), Function.identity()));
        List<ExcludedDocument> excludedDocuments = excluded.stream().map(d -> {
            DocumentVersion v = latest.get(d.getDocumentId());
            return new ExcludedDocument(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(),
                    d.getDocumentType(),
                    v == null ? null : v.getDocumentVersionId(),
                    v == null ? null : v.getDocumentVersionNo(),
                    v == null ? null : v.getDocumentApprovalStatus());
        }).toList();
        return new CurrentBaselineResponse(current, excludedDocuments);
    }

    /** A-16 기준선 이력 (프로젝트 멤버) — 버전 번호 내림차순 */
    public PageResponse<BaselineSummaryResponse> list(UUID projectId, CurrentMember member, int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Page<Baseline> baselines = baselineRepository.findByProjectAndDeletedAtIsNull(project,
                PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "baselineVersionNo")));
        Map<UUID, Long> counts = baselines.isEmpty() ? Map.of()
                : baselineDocumentRepository.countByBaselines(baselines.getContent()).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
        Set<UUID> used = usedAsEvidenceForDisplay(baselines.getContent());
        List<BaselineSummaryResponse> content = baselines.getContent().stream()
                .map(b -> BaselineSummaryResponse.of(b, counts.getOrDefault(b.getBaselineId(), 0L), deleteBlockedReason(project, b, used)))
                .toList();
        return PageResponse.of(baselines, content);
    }

    /** 기준선 휴지통 (프로젝트 멤버) */
    public List<BaselineSummaryResponse> listTrash(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        List<Baseline> trashed = baselineRepository.findByProjectAndDeletedAtIsNotNullOrderByDeletedAtDesc(project);
        Map<UUID, Long> counts = trashed.isEmpty() ? Map.of()
                : baselineDocumentRepository.countByBaselines(trashed).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
        Set<UUID> used = usedAsEvidenceForDisplay(trashed);
        return trashed.stream().map(b -> BaselineSummaryResponse.of(b, counts.getOrDefault(b.getBaselineId(), 0L),
                b.getChangeAgreementId() != null || used.contains(b.getBaselineId()) ? "판단·합의에 쓰인 기준선이에요." : null)).toList();
    }

    /**
     * 기준선 삭제 (휴지통, 이 프로젝트의 PM). 현재 기준선, 가장 최근 기준선, 판단·합의에 쓰인 기준선은 지울 수 없다.
     * 버전 번호는 다시 매기지 않는다 (지난 기록과 어긋나지 않게).
     */
    @Transactional
    public void delete(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline baseline = getBaseline(project, baselineId);
        if (baseline.isDeleted()) {
            return;
        }
        String blocked = deleteBlockedReason(project, baseline, usedAsEvidence(baseline));
        if (blocked != null) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DELETE_BLOCKED, blocked);
        }
        baseline.delete(member.companyMemberId());
    }

    /** 휴지통에서 복원 (PM) */
    @Transactional
    public void restore(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline baseline = getBaseline(project, baselineId);
        if (!baseline.isDeleted()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND);
        }
        baseline.restore();
    }

    /** 완전 삭제 (PM) — 휴지통에 있고 판단·합의에 쓰이지 않은 기준선만. 기준선 문서 연결과 기준선 행을 지운다 (문서는 남는다) */
    @Transactional
    public void purge(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Baseline baseline = getBaseline(project, baselineId);
        if (!baseline.isDeleted()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND);
        }
        if (baseline.getChangeAgreementId() != null || !usedAsEvidence(baseline).isEmpty()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DELETE_BLOCKED, "판단·합의에 쓰인 기준선은 완전 삭제할 수 없어요.");
        }
        baselineDocumentRepository.deleteAll(baselineDocumentRepository.findWithVersionByBaseline(baseline));
        baselineRepository.delete(baseline);
    }

    /** 삭제·완전 삭제 판단: 변경 처리 서비스에 물어본다. 연결되지 않았으면 오류로 막는다(근거 기록 보호) */
    private Set<UUID> usedAsEvidence(Baseline b) {
        if (b.getChangeAgreementId() != null) {
            return Set.of(b.getBaselineId());
        }
        try {
            return changeRequestFacade.baselinesUsedAsEvidence(List.of(b.getBaselineId()));
        } catch (RuntimeException e) {
            log.warn("기준선 근거 사용 여부를 확인하지 못해 삭제를 막습니다: {}", e.getMessage());
            throw new BusinessException(ProjectErrorCode.BASELINE_USAGE_UNAVAILABLE);
        }
    }

    /** 목록 표시용: 과거 기준선만 한 번에 묻는다. 변경 처리 서비스가 응답하지 않으면 표시만 생략하고 삭제 때 다시 확인한다 */
    private Set<UUID> usedAsEvidenceForDisplay(List<Baseline> baselines) {
        List<UUID> ids = baselines.stream().filter(b -> !b.isActive() && b.getChangeAgreementId() == null).map(Baseline::getBaselineId).toList();
        if (ids.isEmpty()) {
            return Set.of();
        }
        try {
            return changeRequestFacade.baselinesUsedAsEvidence(ids);
        } catch (RuntimeException e) {
            log.warn("기준선 근거 사용 여부를 확인하지 못했습니다: {}", e.getMessage());
            return Set.of();
        }
    }

    /** 삭제할 수 없는 이유 (없으면 null) */
    private String deleteBlockedReason(Project project, Baseline b, Set<UUID> usedAsEvidence) {
        if (b.isActive()) {
            return "현재 적용 중인 기준선은 삭제할 수 없어요. 새 기준선을 만들어 바꿔 주세요.";
        }
        if (b.getBaselineVersionNo() >= baselineRepository.findMaxVersionNo(project)) {
            return "가장 최근 기준선은 삭제할 수 없어요.";
        }
        if (b.getChangeAgreementId() != null || usedAsEvidence.contains(b.getBaselineId())) {
            return "변경 판단·합의의 근거로 쓰인 기준선이라 기록을 지키기 위해 삭제할 수 없어요.";
        }
        return null;
    }

    /** A-17 기준선 상세 (프로젝트 멤버) — SUPERSEDED·ENDED도 조회 */
    public BaselineDetailResponse get(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        return toDetail(project, getBaseline(project, baselineId));
    }

    /** 서비스 간 내부 조회. 호출 서비스에서 사용자 프로젝트 접근을 먼저 확인한다. */
    public BaselineDetailResponse getForInternal(UUID projectId, UUID baselineId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
        return toDetail(project, getBaseline(project, baselineId));
    }

    /** A-19 재분석 대상 CR 건수 — 이 기준선으로 검토 중인 진행 중 변경 요청 수 (B) (프로젝트 멤버) */
    public ReanalysisTargetResponse countReanalysisTargets(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Baseline baseline = getBaseline(project, baselineId);
        return new ReanalysisTargetResponse(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                changeRequestFacade.countReanalysisTargets(baseline.getBaselineId()));
    }

    /** 현재 기준선에 들어 있는 문서 ID (A-11 includedInCurrentBaseline) */
    public Set<UUID> findCurrentBaselineDocumentIds(Project project) {
        return findActive(project)
                .map(b -> baselineDocumentRepository.findWithVersionByBaseline(b).stream()
                        .map(bd -> bd.getDocumentVersion().getDocument().getDocumentId())
                        .collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    // ===== 내부 =====

    private Optional<Baseline> findActive(Project project) {
        return baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE);
    }

    private Baseline getBaseline(Project project, UUID baselineId) {
        return baselineRepository.findByBaselineIdAndProject(baselineId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
    }

    private List<BaselineDocumentInput> currentInputs(Baseline current) {
        return baselineDocumentRepository.findWithVersionByBaseline(current).stream()
                .map(bd -> new BaselineDocumentInput(bd.getDocumentVersion().getDocumentVersionId(), bd.getJudgmentRole()))
                .toList();
    }

    private static void requireIncluded(List<BaselineDocumentInput> inputs, UUID documentVersionId) {
        if (inputs.stream().noneMatch(in -> in.documentVersionId().equals(documentVersionId))) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_NOT_FOUND);
        }
    }

    private static String reasonOr(String reason, String fallback) {
        return reason == null || reason.isBlank() ? fallback : reason;
    }

    /** 바꾸기는 현재(ACTIVE) 기준선을 기준으로만 */
    private Baseline getCurrentBaseline(Project project, UUID baselineId) {
        Baseline baseline = getBaseline(project, baselineId);
        if (!baseline.isActive()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_NOT_CURRENT);
        }
        return baseline;
    }

    /** 기존 기준선에서 승계하는 버전은 유지하고, 신규 편입 버전에 색인 완료를 요구한다. */
    private void requireReadyForNewDocuments(Project project, List<BaselineDocumentInput> inputs, Set<UUID> carried) {
        List<BaselineDocumentInput> added = inputs.stream().filter(i -> !carried.contains(i.documentVersionId())).toList();
        if (!added.isEmpty()) {
            requireReady(resolveVersions(project, added));
        }
    }

    private void requireReady(List<DocumentVersion> versions) {
        if (versions.stream().anyMatch(v -> v.getExtractionStatus() == ProcessingStatus.FAILED)) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_EXTRACTION_FAILED);
        }
        if (versions.stream().anyMatch(v -> v.getExtractionStatus() != ProcessingStatus.READY)) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_NOT_READY);
        }
    }

    private List<DocumentVersion> resolveVersions(Project project, List<BaselineDocumentInput> inputs) {
        List<UUID> versionIds = inputs.stream().map(BaselineDocumentInput::documentVersionId).toList();
        if (new HashSet<>(versionIds).size() != versionIds.size()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DUPLICATE_DOCUMENT);
        }
        Map<UUID, DocumentVersion> found = documentVersionRepository.findAllInProject(versionIds, project).stream()
                .collect(Collectors.toMap(DocumentVersion::getDocumentVersionId, Function.identity()));
        if (found.size() != versionIds.size()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND);
        }
        List<DocumentVersion> versions = versionIds.stream().map(found::get).toList();
        if (versions.stream().anyMatch(v -> v.getDocument().isDeleted())) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_NOT_FOUND);
        }
        if (versions.stream().anyMatch(v -> v.getDocument().getDocumentType().isImpactOnly())) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "일정·공수 자료는 영향 산정 전용이며 계약 기준선에 포함할 수 없습니다.");
        }
        long documentCount = versions.stream().map(v -> v.getDocument().getDocumentId()).distinct().count();
        if (documentCount != versions.size()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DUPLICATE_DOCUMENT);
        }
        return versions;
    }

    private BaselineCreateResponse createBaseline(Project project, List<BaselineDocumentInput> inputs,
                                                  LocalDate effectiveDate, String changeReason, UUID createdBy) {
        return createBaseline(project, inputs, effectiveDate, changeReason, createdBy, false);
    }

    private BaselineCreateResponse createBaseline(Project project, List<BaselineDocumentInput> inputs,
                                                  LocalDate effectiveDate, String changeReason, UUID createdBy,
                                                  boolean fromAgreement) {
        if (inputs.isEmpty()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_EMPTY);
        }
        List<DocumentVersion> versions = resolveVersions(project, inputs);
        // 이전 기준선: 현재 기준선, 없으면 가장 최근(종료된) 기준선
        Baseline active = findActive(project).orElse(null);
        Baseline previous = active != null ? active
                : baselineRepository.findFirstByProjectOrderByBaselineVersionNoDesc(project).orElse(null);
        if (active != null) {
            active.supersede();
        }
        int versionNo = baselineRepository.findMaxVersionNo(project) + 1;
        Baseline baseline = baselineRepository.save(Baseline.createActive(project, versionNo,
                effectiveDate != null ? effectiveDate : BusinessTime.today(),
                changeReason == null || changeReason.isBlank() ? null : changeReason.trim(), createdBy));
        List<BaselineDocument> rows = new ArrayList<>();
        for (int i = 0; i < versions.size(); i++) {
            rows.add(BaselineDocument.create(baseline, versions.get(i), inputs.get(i).roleOrDefault())
                    .withSelectionReason(inputs.get(i).selectionReason()));
        }
        baselineDocumentRepository.saveAll(rows);
        UUID previousBaselineId = previous == null ? null : previous.getBaselineId();
        // 이전 기준선으로 검토 중이던 진행 중 변경 요청 수 (B). 첫 기준선이면 대상이 없다
        int reanalysisTargetCount = previousBaselineId == null ? 0
                : Math.toIntExact(changeRequestFacade.countReanalysisTargets(previousBaselineId));
        // B가 같은 트랜잭션(BEFORE_COMMIT)에서 받아 대상 CR을 재분석 필요로 표시한다
        eventPublisher.publishEvent(new BaselineChangedEvent(project.getProjectId(), previousBaselineId,
                baseline.getBaselineId(), baseline.getBaselineVersionNo(), createdBy, baseline.getCreatedAt(), fromAgreement));
        return new BaselineCreateResponse(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                previousBaselineId, reanalysisTargetCount, processingWarnings(versions));
    }

    /**
     * 판단 근거(BASELINE)로 넣는 버전을 확정본(APPROVED)으로 처리한다 (#125, 정책: 판단 근거로 넣기 = 확정).
     * 회의·보고·참고(OTHER) 문서는 판단 근거가 될 수 없다. 참고용(REFERENCE)은 승인 상태를 바꾸지 않는다.
     */
    private void confirmBaselineVersions(Project project, List<BaselineDocumentInput> inputs) {
        List<BaselineDocumentInput> judged = inputs.stream()
                .filter(in -> in.roleOrDefault() == JudgmentRole.BASELINE).toList();
        if (judged.isEmpty()) {
            return;
        }
        List<DocumentVersion> versions = resolveVersions(project, judged);
        if (versions.stream().anyMatch(v -> v.getDocument().getDocumentType() == DocumentType.OTHER)) {
            throw new BusinessException(ProjectErrorCode.BASELINE_ROLE_NOT_ALLOWED);
        }
        versions.stream()
                .filter(v -> v.getDocumentApprovalStatus() != DocumentApprovalStatus.APPROVED)
                .forEach(v -> v.changeApprovalStatus(DocumentApprovalStatus.APPROVED));
    }

    /** 색인이 끝나지 않은 문서는 경고만 하고 기준선에는 그대로 넣는다 */
    private List<BaselineCreateResponse.Warning> processingWarnings(List<DocumentVersion> versions) {
        return versions.stream()
                .filter(v -> !v.isProcessingReady())
                .map(v -> new BaselineCreateResponse.Warning(v.getDocumentVersionId(),
                        BaselineCreateResponse.PROCESSING_NOT_READY))
                .toList();
    }

    private BaselineDetailResponse toDetail(Project project, Baseline baseline) {
        Map<UUID, Integer> latestVersionNos = documentVersionRepository.findLatestVersionNos(project).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Integer) row[1]));
        List<BaselineDocumentResponse> documents = baselineDocumentRepository.findWithVersionByBaseline(baseline).stream()
                .sorted(Comparator.comparing(bd -> bd.getDocumentVersion().getDocument(), DOCUMENT_ORDER))
                .map(bd -> {
                    DocumentVersion v = bd.getDocumentVersion();
                    Document d = v.getDocument();
                    return new BaselineDocumentResponse(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(),
                            d.getDocumentType(), v.getDocumentVersionId(), v.getDocumentVersionNo(),
                            latestVersionNos.get(d.getDocumentId()), v.getDocumentApprovalStatus(),
                            bd.getJudgmentRole(), DocumentRoleDisplay.of(bd.getJudgmentRole(),
                            v.getDocumentApprovalStatus()), v.getDocumentEffectiveDate(), v.getCreatedAt(),
                            v.getExtractionStatus(), bd.getSelectionReason());
                })
                .toList();
        return BaselineDetailResponse.of(baseline, documents);
    }
}
