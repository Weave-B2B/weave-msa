package com.weave.project.service;

import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineChangeRequest;
import com.weave.project.dto.BaselineChangedEvent;
import com.weave.project.dto.BaselineCreateRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineDetailResponse;
import com.weave.project.dto.BaselineDetailResponse.BaselineDocumentResponse;
import com.weave.project.dto.BaselineSummaryResponse;
import com.weave.project.dto.CurrentBaselineResponse;
import com.weave.project.dto.CurrentBaselineResponse.ExcludedDocument;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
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
 * A. 기준선 (A-15 ~ A-18). 기준선은 수정하지 않고, 바뀔 때마다 새 버전을 만들고 이전 ACTIVE를 SUPERSEDED로 바꾼다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BaselineService {

    /** 문서 유형 우선순위(CHANGE_ORDER → … → OTHER), 같은 유형은 제목순 */
    private static final Comparator<Document> DOCUMENT_ORDER =
            Comparator.comparing(Document::getDocumentType).thenComparing(Document::getDocumentTitle);

    private final BaselineRepository baselineRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final ProjectAccessChecker accessChecker;
    private final ChangeRequestFacade changeRequestFacade;
    private final ApplicationEventPublisher eventPublisher;

    /** A-18 기준선 변경 (이 프로젝트의 PM) */
    @Transactional
    public BaselineCreateResponse create(UUID projectId, CurrentMember member, BaselineCreateRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        // TODO(E 연결): changeAgreementId 저장 (baseline 테이블에 컬럼 추가 필요)
        return createBaseline(project, request.documentVersionIds(), request.baselineEffectiveDate(),
                request.changeReason().trim(), member.companyMemberId());
    }

    /**
     * A-12·A-13의 baselineChange: 현재 기준선 문서 + 새 버전 (같은 문서의 이전 버전은 새 버전으로 교체).
     * 호출하는 쪽에서 프로젝트를 잠근 상태여야 한다.
     */
    @Transactional
    public BaselineCreateResponse createWithNewVersion(Project project, DocumentVersion newVersion,
                                                       BaselineChangeRequest change, UUID createdBy) {
        UUID documentId = newVersion.getDocument().getDocumentId();
        List<UUID> versionIds = new ArrayList<>();
        findActive(project).ifPresent(current -> baselineDocumentRepository.findWithVersionByBaseline(current).stream()
                .map(BaselineDocument::getDocumentVersion)
                .filter(v -> !v.getDocument().getDocumentId().equals(documentId))
                .forEach(v -> versionIds.add(v.getDocumentVersionId())));
        versionIds.add(newVersion.getDocumentVersionId());
        return createBaseline(project, versionIds, change.baselineEffectiveDate(), change.changeReason().trim(), createdBy);
    }

    /** A-15 현재 기준선 (프로젝트 멤버) */
    public CurrentBaselineResponse getCurrent(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        BaselineDetailResponse current = findActive(project).map(b -> toDetail(project, b)).orElse(null);

        Set<UUID> includedDocumentIds = current == null ? Set.of()
                : current.documents().stream().map(BaselineDocumentResponse::documentId).collect(Collectors.toSet());
        List<Document> excluded = documentRepository.findByProject(project).stream()
                .filter(d -> !includedDocumentIds.contains(d.getDocumentId()))
                .sorted(DOCUMENT_ORDER)
                .toList();
        Map<UUID, DocumentVersion> latest = excluded.isEmpty() ? Map.of()
                : documentVersionRepository.findLatestByDocuments(excluded).stream()
                .collect(Collectors.toMap(v -> v.getDocument().getDocumentId(), Function.identity()));

        List<ExcludedDocument> excludedDocuments = excluded.stream().map(d -> {
            DocumentVersion v = latest.get(d.getDocumentId());
            return new ExcludedDocument(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentType(),
                    v == null ? null : v.getDocumentVersionId(),
                    v == null ? null : v.getDocumentVersionNo(),
                    v == null ? null : v.getDocumentApprovalStatus());
        }).toList();
        return new CurrentBaselineResponse(current, excludedDocuments);
    }

    /** A-16 기준선 이력 (프로젝트 멤버) — 버전 번호 내림차순 */
    public PageResponse<BaselineSummaryResponse> list(UUID projectId, CurrentMember member, int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Page<Baseline> baselines = baselineRepository.findByProject(project,
                PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "baselineVersionNo")));
        Map<UUID, Long> counts = baselines.isEmpty() ? Map.of()
                : baselineDocumentRepository.countByBaselines(baselines.getContent()).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
        List<BaselineSummaryResponse> content = baselines.getContent().stream()
                .map(b -> BaselineSummaryResponse.of(b, counts.getOrDefault(b.getBaselineId(), 0L)))
                .toList();
        return PageResponse.of(baselines, content);
    }

    /** A-17 기준선 상세 (프로젝트 멤버) — SUPERSEDED도 조회 */
    public BaselineDetailResponse get(UUID projectId, UUID baselineId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Baseline baseline = baselineRepository.findByBaselineIdAndProject(baselineId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
        return toDetail(project, baseline);
    }

    /** 현재 기준선에 들어간 문서 ID (A-11 includedInCurrentBaseline) */
    public Set<UUID> findCurrentBaselineDocumentIds(Project project) {
        return findActive(project)
                .map(b -> baselineDocumentRepository.findWithVersionByBaseline(b).stream()
                        .map(bd -> bd.getDocumentVersion().getDocument().getDocumentId())
                        .collect(Collectors.toSet()))
                .orElse(Set.of());
    }

    private Optional<Baseline> findActive(Project project) {
        return baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE);
    }

    private BaselineCreateResponse createBaseline(Project project, List<UUID> versionIds, LocalDate effectiveDate,
                                                  String changeReason, UUID createdBy) {
        if (new HashSet<>(versionIds).size() != versionIds.size()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DUPLICATE_DOCUMENT);
        }
        Map<UUID, DocumentVersion> found = documentVersionRepository.findAllInProject(versionIds, project).stream()
                .collect(Collectors.toMap(DocumentVersion::getDocumentVersionId, Function.identity()));
        if (found.size() != versionIds.size()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND);
        }
        List<DocumentVersion> versions = versionIds.stream().map(found::get).toList();   // 요청 순서 유지
        long documentCount = versions.stream().map(v -> v.getDocument().getDocumentId()).distinct().count();
        if (documentCount != versions.size()) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DUPLICATE_DOCUMENT);
        }
        if (versions.stream().anyMatch(v -> !v.isApproved())) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_NOT_APPROVED);
        }

        Baseline previous = findActive(project).orElse(null);
        if (previous != null) {
            previous.supersede();
        }
        int versionNo = baselineRepository.findMaxVersionNo(project) + 1;
        Baseline baseline = baselineRepository.save(
                Baseline.createActive(project, versionNo, effectiveDate, changeReason, createdBy));
        baselineDocumentRepository.saveAll(versions.stream().map(v -> BaselineDocument.create(baseline, v)).toList());

        // 색인이 끝나지 않은 문서는 경고만 하고 기준선에는 그대로 넣는다
        List<BaselineCreateResponse.Warning> warnings = versions.stream()
                .filter(v -> !v.isProcessingReady())
                .map(v -> new BaselineCreateResponse.Warning(v.getDocumentVersionId(),
                        BaselineCreateResponse.PROCESSING_NOT_READY))
                .toList();
        UUID previousBaselineId = previous == null ? null : previous.getBaselineId();

        // 이전 기준선으로 검토 중이던 진행 중 변경 요청 수 (B). 첫 기준선이면 대상이 없다
        int reanalysisTargetCount = previousBaselineId == null ? 0
                : Math.toIntExact(changeRequestFacade.countReanalysisTargets(previousBaselineId));

        // B가 같은 트랜잭션(BEFORE_COMMIT)에서 받아 대상 CR을 재분석 필요로 표시한다
        eventPublisher.publishEvent(new BaselineChangedEvent(project.getProjectId(), previousBaselineId,
                baseline.getBaselineId(), baseline.getBaselineVersionNo(), createdBy, baseline.getCreatedAt()));

        return new BaselineCreateResponse(baseline.getBaselineId(), baseline.getBaselineVersionNo(),
                previousBaselineId, reanalysisTargetCount, warnings);
    }

    private BaselineDetailResponse toDetail(Project project, Baseline baseline) {
        Map<UUID, Integer> latestVersionNos = documentVersionRepository.findLatestVersionNos(project).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Integer) row[1]));
        List<BaselineDocumentResponse> documents = baselineDocumentRepository.findWithVersionByBaseline(baseline).stream()
                .map(BaselineDocument::getDocumentVersion)
                .sorted(Comparator.comparing(DocumentVersion::getDocument, DOCUMENT_ORDER))
                .map(v -> {
                    Document d = v.getDocument();
                    return new BaselineDocumentResponse(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentType(),
                            v.getDocumentVersionId(), v.getDocumentVersionNo(),
                            latestVersionNos.get(d.getDocumentId()),
                            v.getDocumentEffectiveDate(), v.getExtractionStatus());
                })
                .toList();
        return BaselineDetailResponse.of(baseline, documents);
    }
}
