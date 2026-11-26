package com.weave.changerequest.service;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.dto.ChangeRequestListResponse;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ChangeRequestSpecifications;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.scope.dto.ScopeSummary;
import com.weave.scope.dto.ScopeSummaryQuery;
import com.weave.scope.facade.ScopeFacade;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.change.integration.ChangeProjectGateway;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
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

        var result = changeRequestRepository.findAll(
                ChangeRequestSpecifications.forProject(projectId, query),
                pageable
        );

        var reviewIds = result.getContent().stream()
                .filter(cr -> cr.getReviewVersion() != null)
                .map(cr -> cr.getReviewVersion().getReviewVersionId())
                .distinct()
                .toList();

        Map<UUID, List<UUID>> itemIdsByReview = reviewIds.isEmpty()
                ? Map.of()
                : requestItemRepository.findIdsForReviews(reviewIds).stream()
                        .collect(Collectors.groupingBy(
                                RequestItemRepository.ReviewItemId::getReviewVersionId,
                                Collectors.mapping(
                                        RequestItemRepository.ReviewItemId::getRequestItemId,
                                        Collectors.toList()
                                )
                        ));

        var summaryQueries = result.getContent().stream().map(cr -> {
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

        Map<UUID, String> aiTitles = firstSourceTitles(result.getContent().stream()
                .map(cr -> cr.getChangeRequestId()).toList());

        var items = result.getContent().stream()
                .map(changeRequest ->
                        new ChangeRequestListResponse.ItemResponse(
                                changeRequest.getChangeRequestId(),
                                changeRequest.getProjectId(),
                                changeRequest.getCompanyMemberId(),
                                changeRequest.getCrNumber(),
                                changeRequest.getChangeRequestTitle(),
                                aiTitles.get(changeRequest.getChangeRequestId()),
                                changeRequest.getPriority(),
                                changeRequest.getProgressStatus(),
                                changeRequest.getNeedsReanalysis(),
                                changeRequest.getCreatedAt(),
                                changeRequest.getReviewVersion() == null ? null
                                        : changeRequest.getReviewVersion().getReviewVersionId(),
                                summaries.get(changeRequest.getChangeRequestId())
                        ))
                .toList();

        return new ChangeRequestListResponse(
                items,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.hasNext()
        );
    }

    /** 변경 요청별 첫 원문의 AI 제목. 회신 메일 제목이 아니라 최초 요청 메일 기준이다 */
    private Map<UUID, String> firstSourceTitles(List<UUID> changeRequestIds) {
        Map<UUID, String> titles = new HashMap<>();
        if (changeRequestIds.isEmpty()) {
            return titles;
        }
        Set<UUID> seen = new HashSet<>();
        for (var row : requestSourceRepository.findTitles(changeRequestIds)) {
            if (seen.add(row.getChangeRequestId()) && row.getTitle() != null) {
                titles.put(row.getChangeRequestId(), row.getTitle());
            }
        }
        return titles;
    }
}
