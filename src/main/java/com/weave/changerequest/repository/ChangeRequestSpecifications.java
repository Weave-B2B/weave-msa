package com.weave.changerequest.repository;

import com.weave.changerequest.dto.ChangeRequestListQuery;
import com.weave.changerequest.entity.ChangeRequest;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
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

            if (query.progressStatus() != null) {
                predicates.add(cb.equal(
                        root.get("progressStatus"),
                        query.progressStatus()
                ));
            }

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
}