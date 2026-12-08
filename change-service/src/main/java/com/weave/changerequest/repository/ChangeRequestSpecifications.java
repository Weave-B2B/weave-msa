package com.weave.changerequest.repository;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.ProgressStatuses;
import com.weave.changerequest.entity.RequestSource;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Locale;
import java.util.UUID;

public final class ChangeRequestSpecifications {

    private ChangeRequestSpecifications() {
    }

    public static Specification<ChangeRequest> forProject(
            UUID projectId,
            ChangeRequestListQuery query
    ) {
        return (root, criteria, cb) -> {
            var predicates = new ArrayList<Predicate>();

            predicates.add(cb.equal(root.get("projectId"), projectId));
            predicates.add(cb.isNull(root.get("deletedAt")));

            if (query.keyword() != null && !query.keyword().isBlank()) {
                String escapedKeyword = query.keyword()
                        .strip()
                        .toLowerCase(Locale.ROOT)
                        .replace("!", "!!")
                        .replace("%", "!%")
                        .replace("_", "!_");

                String pattern = "%" + escapedKeyword + "%";

                predicates.add(cb.or(
                        cb.like(
                                cb.lower(root.get("changeRequestTitle")),
                                pattern,
                                '!'
                        ),
                        cb.like(
                                cb.lower(root.get("crNumber")),
                                pattern,
                                '!'
                        )
                ));
            }

            predicates.add(statusFilter(root, cb, query.progressStatus()));

            if (query.priority() != null) {
                predicates.add(cb.equal(
                        root.get("priority"),
                        query.priority()
                ));
            }

            if (query.assigneeMemberId() != null) {
                predicates.add(cb.equal(
                        root.get("companyMemberId"),
                        query.assigneeMemberId()
                ));
            }

            if (query.createdFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(
                        root.get("createdAt"),
                        query.createdFrom()
                ));
            }

            if (query.createdTo() != null) {
                predicates.add(cb.lessThan(
                        root.get("createdAt"),
                        query.createdTo()
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /** 워크스페이스 전체 목록(#124): 접근 가능한 프로젝트 안에서 상태·검색어(제목·요청번호·요청자)로 거른다 */
    public static Specification<ChangeRequest> forProjects(
            Collection<UUID> projectIds,
            String keyword,
            String progressStatus
    ) {
        return (root, criteria, cb) -> {
            var predicates = new ArrayList<Predicate>();
            predicates.add(root.get("projectId").in(projectIds));
            predicates.add(cb.isNull(root.get("deletedAt")));

            if (keyword != null && !keyword.isBlank()) {
                String pattern = "%" + keyword.strip().toLowerCase(Locale.ROOT)
                        .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                Subquery<UUID> requester = criteria.subquery(UUID.class);
                Root<RequestSource> source = requester.from(RequestSource.class);
                requester.select(source.get("requestSourceId")).where(
                        cb.equal(source.get("changeRequest"), root),
                        cb.like(cb.lower(source.get("requester")), pattern, '!'));
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("changeRequestTitle")), pattern, '!'),
                        cb.like(cb.lower(root.get("crNumber")), pattern, '!'),
                        cb.exists(requester)));
            }

            predicates.add(statusFilter(root, cb, progressStatus));

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    /** 상태를 지정하지 않으면 변경요청이 아닌 메일(DISMISSED)을 뺀다 (#85) */
    private static Predicate statusFilter(Root<ChangeRequest> root, jakarta.persistence.criteria.CriteriaBuilder cb,
                                          String progressStatus) {
        return progressStatus != null
                ? cb.equal(root.get("progressStatus"), progressStatus)
                : cb.notEqual(root.get("progressStatus"), ProgressStatuses.DISMISSED);
    }
}
