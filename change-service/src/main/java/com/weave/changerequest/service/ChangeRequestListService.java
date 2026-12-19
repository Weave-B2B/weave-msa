package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.dto.WorkspaceChangeRequestListQuery;
import com.weave.changerequest.dto.WorkspaceChangeRequestListResponse;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.repository.ChangeRequestFavoriteRepository;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ChangeRequestSpecifications;
import com.weave.changerequest.repository.RequestKindSql;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.facade.ScopeFacade;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.estimate.dto.EstimateBrief;
import com.weave.estimate.facade.EstimateFacade;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * CR-02: 프로젝트별 변경 요청 목록 조회.
 *
 * A의 프로젝트 존재 확인과 G의 프로젝트 접근 검사를 사용한다.
 * C의 범위 요약을 일괄 조회한다. G 조회 권한을 확인하며, 실제 JWT 요청자 전달은 추후 연동한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestListService {

    private final ChangeRequestRepository changeRequestRepository;
    private final Validator validator;
    private final ChangeProjectGateway projectFacade;
    private final ChangeIdentityGateway commonFacade;
    private final RequestItemRepository requestItemRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final ScopeFacade scopeFacade;
    private final OrchestrationFacade orchestrationFacade;
    private final ChangeRequestFavoriteRepository favoriteRepository;
    private final ChangeRequestViewService viewService;
    private final PlatformTransactionManager transactionManager;
    private final EstimateFacade estimateFacade;

    /** 목록 항목에 싣는 원문 출처 최대 개수 (수신함 카드 하단 행) */
    private static final int MAX_LIST_SOURCES = 3;

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ChangeRequestListResponse getList(
            UUID projectId,
            UUID actorMemberId,
            ChangeRequestListQuery query
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }

        if (projectId == null || query == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var violations = validator.validate(query);

        if (!violations.isEmpty()) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    violations.iterator().next().getMessage()
            );
        }

        if ((query.progressStatus() != null
                && query.progressStatus().isBlank())
                || (query.priority() != null
                && query.priority().isBlank())) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "상태와 우선순위는 공백일 수 없습니다."
            );
        }

        if (query.createdFrom() != null
                && query.createdTo() != null
                && !query.createdFrom().isBefore(query.createdTo())) {
            throw new BusinessException(
                    GlobalErrorCode.INVALID_INPUT,
                    "등록일 종료 시각은 시작 시각보다 뒤여야 합니다."
            );
        }

        projectFacade.requireProject(projectId);
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);

        var pageable = PageRequest.of(
                query.page(),
                query.size(),
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("changeRequestId")
                )
        );

        var joinedAt = commonFacade.getMemberJoinedAt(actorMemberId);
        var read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        // reviewVersion 지연 로딩과 신규 표시 조회를 여기서 끝내고 응답 객체만 반환한다.
        var response = read.execute(status -> {
            var result = changeRequestRepository.findAll(
                    ChangeRequestSpecifications.forProject(projectId, query), pageable);
            var items = toItems(result.getContent(), actorMemberId, joinedAt);
            return new ChangeRequestListResponse(items, result.getNumber(), result.getSize(),
                    result.getTotalElements(), result.getTotalPages(), result.hasNext());
        });
        return new ChangeRequestListResponse(withEstimates(response.items(), actorMemberId), response.page(),
                response.size(), response.totalElements(), response.totalPages(), response.hasNext());
    }

    /**
     * #124: 워크스페이스 전체 변경 요청 목록. 로그인 사용자가 참여 중인 프로젝트의 요청만 보여 준다.
     * 프로젝트 필터에 접근 권한이 없는 ID가 섞이면 그 ID는 무시한다.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public WorkspaceChangeRequestListResponse getWorkspaceList(UUID actorMemberId, WorkspaceChangeRequestListQuery query) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (query == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        var violations = validator.validate(query);
        if (!violations.isEmpty()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, violations.iterator().next().getMessage());
        }
        if (!"NEWEST".equals(query.sort()) && !query.oldestFirst()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "정렬은 NEWEST 또는 OLDEST만 쓸 수 있습니다.");
        }

        Set<UUID> accessible = new LinkedHashSet<>(commonFacade.getProjectIdsOf(actorMemberId));
        if (!query.projectIds().isEmpty()) {
            accessible.retainAll(query.projectIds());
        }
        if (accessible.isEmpty()) {
            return new WorkspaceChangeRequestListResponse(List.of(), query.page(), query.size(), 0, 0, false);
        }
        // 참여 목록은 회원 상태를 보지 않으므로, 한 프로젝트의 조회 권한 검사로 활성 회원인지 확인한다
        commonFacade.assertChangeRequestPermission(actorMemberId, accessible.iterator().next(), ChangeRequestAction.READ);

        var joinedAt = commonFacade.getMemberJoinedAt(actorMemberId);
        Sort.Direction direction = query.oldestFirst() ? Sort.Direction.ASC : Sort.Direction.DESC;
        var read = new TransactionTemplate(transactionManager);
        read.setReadOnly(true);
        // 엔티티·reviewVersion은 여기서만 읽고 항목·페이지·프로젝트 ID만 이름표 조회에 넘긴다.
        var page = read.execute(status -> {
            var result = changeRequestRepository.findAll(
                    ChangeRequestSpecifications.forProjects(accessible, query.keyword(), query.progressStatus()),
                    PageRequest.of(query.page(), query.size(),
                            Sort.by(new Sort.Order(direction, "createdAt"), new Sort.Order(direction, "changeRequestId"))));
            var items = toItems(result.getContent(), actorMemberId, joinedAt);
            return new WorkspacePage(new ChangeRequestListResponse(items, result.getNumber(), result.getSize(),
                    result.getTotalElements(), result.getTotalPages(), result.hasNext()),
                    result.getContent().stream().map(ChangeRequest::getProjectId).distinct().toList());
        });
        var labels = projectFacade.getProjectLabels(page.projectIds());
        var response = page.response();
        var items = withEstimates(response.items(), actorMemberId).stream().map(item -> {
            var label = labels.get(item.projectId());
            return new WorkspaceChangeRequestListResponse.ItemResponse(item,
                    label == null ? null : label.projectName(), label == null ? null : label.customerName());
        }).toList();
        return new WorkspaceChangeRequestListResponse(items, response.page(), response.size(),
                response.totalElements(), response.totalPages(), response.hasNext());
    }

    /**
     * 산정 요약을 붙인다. 읽기 트랜잭션 밖에서 호출한다 (단가표·권한 원격 조회 중 DB 연결을 잡지 않도록).
     * 원가는 프로젝트 PM·회사 관리자(UPDATE 권한)에게만 남긴다. 권한 확인이 실패해도 목록은 내려주고 원가만 뺀다.
     */
    private List<ChangeRequestListResponse.ItemResponse> withEstimates(
            List<ChangeRequestListResponse.ItemResponse> items, UUID actorMemberId) {
        Map<UUID, List<UUID>> itemIdsByReview = new LinkedHashMap<>();
        for (var item : items) {
            if (item.reviewVersionId() != null && !item.items().isEmpty()) {
                itemIdsByReview.put(item.reviewVersionId(), item.items().stream()
                        .map(ChangeRequestListResponse.RequestItemResponse::requestItemId).toList());
            }
        }
        if (itemIdsByReview.isEmpty()) {
            return items;
        }
        Map<UUID, EstimateBrief> briefs = estimateFacade.briefs(itemIdsByReview);
        if (briefs.isEmpty()) {
            return items;
        }
        Map<UUID, Boolean> costVisible = new java.util.HashMap<>();
        return items.stream().map(item -> {
            EstimateBrief brief = item.reviewVersionId() == null ? null : briefs.get(item.reviewVersionId());
            if (brief == null) {
                return item;
            }
            boolean visible = costVisible.computeIfAbsent(item.projectId(), projectId -> canSeeCost(actorMemberId, projectId));
            return item.withEstimate(visible ? brief : brief.withoutCost());
        }).toList();
    }

    private boolean canSeeCost(UUID actorMemberId, UUID projectId) {
        try {
            commonFacade.assertCanReadCost(actorMemberId, projectId);
            return true;
        } catch (BusinessException exception) {
            return false;
        }
    }

    private record WorkspacePage(ChangeRequestListResponse response, List<UUID> projectIds) {}

    /** 변경 요청 → 목록 항목 (범위 요약·첫 원문 출처를 일괄 조회해 붙인다) */
    private List<ChangeRequestListResponse.ItemResponse> toItems(List<ChangeRequest> content, UUID actorMemberId, java.time.OffsetDateTime joinedAt) {
        if (content.isEmpty()) {
            return List.of();
        }
        var reviewIds = content.stream()
                .filter(cr -> cr.getReviewVersion() != null)
                .map(cr -> cr.getReviewVersion().getReviewVersionId())
                .distinct()
                .toList();

        Map<UUID, List<RequestItemRepository.ReviewItemId>> itemsByReview = reviewIds.isEmpty()
                ? Map.of()
                : requestItemRepository.findIdsForReviews(reviewIds).stream()
                        .collect(Collectors.groupingBy(RequestItemRepository.ReviewItemId::getReviewVersionId,
                                LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<UUID>> itemIdsByReview = itemsByReview.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().stream()
                        .map(RequestItemRepository.ReviewItemId::getRequestItemId).toList()));

        var summaryQueries = content.stream().map(cr -> {
            var review = cr.getReviewVersion();
            if (review != null && (!cr.getProjectId().equals(review.getProjectId())
                    || !cr.getChangeRequestId().equals(
                            review.getChangeRequest().getChangeRequestId()))) {
                throw new BusinessException(
                        GlobalErrorCode.CONFLICT,
                        "현재 검토 버전의 소속 정보가 올바르지 않습니다."
                );
            }
            UUID reviewId = review == null ? null : review.getReviewVersionId();
            return new ScopeSummaryQuery(
                    cr.getChangeRequestId(), reviewId,
                    reviewId == null ? List.of()
                            : itemIdsByReview.getOrDefault(reviewId, List.of())
            );
        }).toList();

        Map<UUID, ScopeSummary> summaries = summaryQueries.isEmpty()
                ? Map.of()
                : scopeFacade.summarize(summaryQueries);

        Map<UUID, List<RequestSourceRepository.ListSource>> sources = sourcesByRequest(content.stream()
                .map(cr -> cr.getChangeRequestId()).toList());
        Map<UUID, String> runStatuses = orchestrationFacade.listRunStatuses(content.stream()
                .map(ChangeRequest::getChangeRequestId).toList());
        Map<UUID, String> displayNos = orchestrationFacade.displayNos(itemRefs(content, itemsByReview));
        Set<UUID> favorites = new java.util.HashSet<>(favoriteRepository.findFavoriteIds(actorMemberId,
                content.stream().map(ChangeRequest::getChangeRequestId).toList()));
        Set<UUID> newIds = viewService.newIds(actorMemberId, content, joinedAt);
        Set<UUID> changeIds = new java.util.HashSet<>(changeRequestRepository.findChangeIds(content.stream()
                .map(ChangeRequest::getChangeRequestId).toList()));

        return content.stream()
                .map(changeRequest -> {
                    var rows = sources.getOrDefault(changeRequest.getChangeRequestId(), List.of());
                    var first = rows.isEmpty() ? null : rows.get(0);
                    return new ChangeRequestListResponse.ItemResponse(
                                changeRequest.getChangeRequestId(),
                                changeRequest.getProjectId(),
                                changeRequest.getCompanyMemberId(),
                                changeRequest.getCrNumber(),
                                changeRequest.getChangeRequestTitle(),
                                first == null ? null : first.getTitle(),
                                changeRequest.getPriority(),
                                changeRequest.getProgressStatus(),
                                changeRequest.getNeedsReanalysis(),
                                changeRequest.getCreatedAt(),
                                changeRequest.getReviewVersion() == null ? null
                                        : changeRequest.getReviewVersion().getReviewVersionId(),
                                summaries.get(changeRequest.getChangeRequestId()),
                                first == null ? null : first.getRequester(),
                                first == null ? null : first.getChannel(),
                                first == null ? null : first.getReceivedAt(),
                                first == null ? null : first.getSummary(),
                                rows.stream().limit(MAX_LIST_SOURCES)
                                        .map(row -> new ChangeRequestListResponse.SourceResponse(row.getChannel(), row.getReceivedAt()))
                                        .toList(),
                                toRequestItems(changeRequest, itemsByReview, summaries.get(changeRequest.getChangeRequestId()), displayNos),
                                runStatuses.get(changeRequest.getChangeRequestId()),
                                favorites.contains(changeRequest.getChangeRequestId()),
                                intakeOf(changeRequest),
                                newIds.contains(changeRequest.getChangeRequestId()),
                                null,
                                changeIds.contains(changeRequest.getChangeRequestId())
                                        ? RequestKindSql.CHANGE : RequestKindSql.INQUIRY
                        );
                })
                .toList();
    }

    /** 변경 요청별 현재 검토 버전 항목 (AI 항목 번호 짝짓기용). 검토 전 요청은 빠진다 */
    private static Map<UUID, List<OrchestrationFacade.ItemRef>> itemRefs(
            List<ChangeRequest> content, Map<UUID, List<RequestItemRepository.ReviewItemId>> itemsByReview) {
        Map<UUID, List<OrchestrationFacade.ItemRef>> refs = new LinkedHashMap<>();
        for (ChangeRequest changeRequest : content) {
            if (changeRequest.getReviewVersion() == null) {
                continue;
            }
            var items = itemsByReview.getOrDefault(changeRequest.getReviewVersion().getReviewVersionId(), List.of());
            if (!items.isEmpty()) {
                refs.put(changeRequest.getChangeRequestId(), items.stream()
                        .map(item -> new OrchestrationFacade.ItemRef(item.getRequestItemId(), item.getContent(), item.getItemType()))
                        .toList());
            }
        }
        return refs;
    }

    /** 현재 검토 버전의 항목 내용 + 범위 요약의 항목별 판단·AI 라벨·AI 화면 항목 번호 (항목 순서). 검토 전이면 빈 목록 */
    private List<ChangeRequestListResponse.RequestItemResponse> toRequestItems(
            ChangeRequest changeRequest, Map<UUID, List<RequestItemRepository.ReviewItemId>> itemsByReview, ScopeSummary summary,
            Map<UUID, String> displayNos) {
        if (changeRequest.getReviewVersion() == null) {
            return List.of();
        }
        Map<UUID, ScopeSummary.ItemStatus> statuses = summary == null || summary.items() == null ? Map.of()
                : summary.items().stream().collect(Collectors.toMap(ScopeSummary.ItemStatus::requestItemId, status -> status));
        return itemsByReview.getOrDefault(changeRequest.getReviewVersion().getReviewVersionId(), List.of()).stream()
                .map(item -> {
                    var status = statuses.get(item.getRequestItemId());
                    return new ChangeRequestListResponse.RequestItemResponse(item.getRequestItemId(), item.getContent(),
                            status == null ? null : status.pmStatus(), status == null ? null : status.aiLabel(),
                            displayNos.get(item.getRequestItemId()));
                })
                .toList();
    }

    /** 변경 요청별 원문 출처(수집 순). 첫 원문이 목록의 AI 제목·출처 기준이다 (회신 메일 아님) */
    private Map<UUID, List<RequestSourceRepository.ListSource>> sourcesByRequest(List<UUID> changeRequestIds) {
        if (changeRequestIds.isEmpty()) {
            return Map.of();
        }
        return requestSourceRepository.findListSources(changeRequestIds).stream()
                .collect(Collectors.groupingBy(RequestSourceRepository.ListSource::getChangeRequestId,
                        LinkedHashMap::new, Collectors.toList()));
    }

    static ChangeRequestListResponse.IntakeResponse intakeOf(ChangeRequest changeRequest) {
        if (changeRequest.getIntakeIntent() == null && !changeRequest.isIntakeReviewRequired()
                && changeRequest.getIntakeMaskingStatus() == null) {
            return null;
        }
        return new ChangeRequestListResponse.IntakeResponse(changeRequest.getIntakeIntent(),
                changeRequest.getIntakeConfidence(), changeRequest.getIntakeReason(),
                changeRequest.isIntakeReviewRequired(), changeRequest.getIntakeMaskingStatus());
    }
}
