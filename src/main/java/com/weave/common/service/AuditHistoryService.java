package com.weave.common.service;

import com.weave.common.dto.AuditEventResponse;
import com.weave.common.entity.AuditEvent;
import com.weave.common.entity.CompanyMember;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AuditEventRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.global.exception.BusinessException;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** G-01/G-02: 회사 관리자 권한으로 CN이 기록한 감사 이벤트를 조회한다. */
@Service
public class AuditHistoryService {
    private final AuditEventRepository auditEventRepository;
    private final CompanyMemberRepository companyMemberRepository;

    public AuditHistoryService(AuditEventRepository auditEventRepository,
                               CompanyMemberRepository companyMemberRepository) {
        this.auditEventRepository = auditEventRepository;
        this.companyMemberRepository = companyMemberRepository;
    }

    @Transactional(readOnly = true)
    public Page<AuditEventResponse> listCompanyHistory(UUID companyId, UUID currentUserId,
                                                       UUID projectId, UUID actorUserId, String action,
                                                       OffsetDateTime from, OffsetDateTime to,
                                                       int page, int size) {
        authorizeAuditRead(companyId, currentUserId);
        validateRange(from, to);
        Specification<AuditEvent> specification = (root, query, cb) -> cb.equal(root.get("companyId"), companyId);
        if (projectId != null) {
            specification = specification.and((root, query, cb) -> cb.equal(root.get("projectId"), projectId));
        }
        if (actorUserId != null) {
            specification = specification.and((root, query, cb) -> cb.equal(root.get("actorUserId"), actorUserId));
        }
        if (action != null && !action.isBlank()) {
            String normalizedAction = action.trim().toUpperCase(Locale.ROOT);
            specification = specification.and((root, query, cb) -> cb.equal(root.get("action"), normalizedAction));
        }
        if (from != null) {
            specification = specification.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.<OffsetDateTime>get("occurredAt"), from));
        }
        if (to != null) {
            specification = specification.and((root, query, cb) -> cb.lessThanOrEqualTo(root.<OffsetDateTime>get("occurredAt"), to));
        }
        return auditEventRepository.findAll(specification, pageable(page, size)).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<AuditEventResponse> listTargetHistory(UUID companyId, UUID currentUserId,
                                                      String targetType, UUID targetId,
                                                      int page, int size) {
        authorizeAuditRead(companyId, currentUserId);
        String normalizedTargetType = targetType == null ? "" : targetType.trim().toUpperCase(Locale.ROOT);
        if (normalizedTargetType.isBlank() || normalizedTargetType.length() > 50) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "targetType은 1~50자여야 합니다.");
        }
        Specification<AuditEvent> specification = (root, query, cb) -> cb.and(
                cb.equal(root.get("companyId"), companyId),
                cb.equal(root.get("targetType"), normalizedTargetType),
                cb.equal(root.get("targetId"), targetId));
        return auditEventRepository.findAll(specification, pageable(page, size)).map(this::toResponse);
    }

    private void authorizeAuditRead(UUID companyId, UUID userId) {
        CompanyMember membership = companyMemberRepository
                .findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(companyId, userId, "ACTIVE")
                .stream().findFirst()
                .orElseThrow(() -> new BusinessException(CommonErrorCode.COMPANY_ACCESS_DENIED));
        if (!RolePermissionService.canManageCompanyMembers(membership.getMemberRole())) {
            throw new BusinessException(CommonErrorCode.AUDIT_READ_FORBIDDEN);
        }
    }

    private void validateRange(OffsetDateTime from, OffsetDateTime to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "from은 to보다 늦을 수 없습니다.");
        }
    }

    private Pageable pageable(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "page는 0 이상, size는 1~100이어야 합니다.");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "occurredAt"));
    }

    private AuditEventResponse toResponse(AuditEvent event) {
        return new AuditEventResponse(event.getAuditEventId(), event.getActorUserId(),
                event.getActorCompanyMemberId(), event.getCompanyId(), event.getProjectId(),
                event.getAction(), event.getTargetType(), event.getTargetId(),
                event.getDetails(), event.getOccurredAt());
    }
}
