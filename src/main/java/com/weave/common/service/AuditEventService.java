package com.weave.common.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.entity.AuditEvent;
import com.weave.common.repository.AuditEventRepository;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CN이 소유하는 변경 행위를 공통 감사 테이블에 남긴다. */
@Service
public class AuditEventService {
    private final AuditEventRepository repository;
    private final ObjectMapper objectMapper;

    public AuditEventService(AuditEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void record(UUID actorUserId, UUID actorCompanyMemberId, UUID companyId, UUID projectId,
                       String action, String targetType, UUID targetId, Map<String, ?> details) {
        String json;
        try {
            json = objectMapper.writeValueAsString(details == null ? Map.of() : details);
        } catch (JsonProcessingException ex) {
            // Audit metadata is constructed internally from simple values; fail closed if serialization fails.
            throw new IllegalStateException("감사 이력 메타데이터를 JSON으로 변환하지 못했습니다.", ex);
        }
        repository.save(AuditEvent.create(actorUserId, actorCompanyMemberId, companyId, projectId,
                action, targetType, targetId, json, OffsetDateTime.now(ZoneOffset.UTC)));
    }
}
