package com.weave.changerequest.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.entity.ChangeRequest;
import com.weave.changerequest.entity.QuestionAnswer;
import com.weave.changerequest.entity.RequestItem;
import com.weave.change.integration.ChangeIdentityGateway.AuditRecord;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.*;

/** B 업무가 만든 DTO·값만 G 감사 계약으로 변환한다. JPA 엔티티를 JSON으로 직렬화하지 않는다. */
@Service
@RequiredArgsConstructor
public class ChangeRequestAuditService {
    private final ChangeIdentityGateway commonFacade;
    private final ChangeProjectGateway projectFacade;
    private final ObjectMapper objectMapper;

    @Transactional
    public void record(UUID projectId, UUID actorId, String targetType, UUID targetId,
                       String action, Map<String, Object> before, Map<String, Object> after,
                       String reason, OffsetDateTime occurredAt) {
        var project = projectFacade.findMembershipContext(projectId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        commonFacade.recordAudit(new AuditRecord(
                project.companyId(), projectId, targetType, targetId, action, actorId,
                before, after, reason, occurredAt
        ));
    }

    public Map<String, Object> snapshot(Object dtoOrValues) {
        return objectMapper.convertValue(dtoOrValues, new TypeReference<Map<String, Object>>() {});
    }

    public Map<String, Object> basicState(ChangeRequest cr) {
        var values = new LinkedHashMap<String, Object>();
        values.put("crNumber", cr.getCrNumber());
        values.put("title", cr.getChangeRequestTitle());
        values.put("priority", cr.getPriority());
        values.put("assigneeMemberId", cr.getCompanyMemberId());
        values.put("progressStatus", cr.getProgressStatus());
        return snapshot(values);
    }

    public List<Map<String, Object>> itemState(List<RequestItem> items) {
        return items.stream().map(item -> {
            var values = new LinkedHashMap<String, Object>();
            values.put("requestItemId", item.getRequestItemId());
            values.put("stableItemKey", item.getStableItemKey());
            values.put("itemType", item.getItemType());
            values.put("content", item.getContent());
            values.put("requestSourceId", item.getRequestSource() == null ? null
                    : item.getRequestSource().getRequestSourceId());
            values.put("sourceStart", item.getSourceStart());
            values.put("sourceEnd", item.getSourceEnd());
            return snapshot(values);
        }).toList();
    }

    public List<Map<String, Object>> questionState(List<QuestionAnswer> questions) {
        return questions.stream().map(q -> {
            var values = new LinkedHashMap<String, Object>();
            values.put("questionAnswerId", q.getQuestionAnswerId());
            values.put("stableQuestionKey", q.getStableQuestionKey());
            values.put("requestItemId", q.getRequestItem() == null ? null : q.getRequestItem().getRequestItemId());
            values.put("question", q.getQuestion());
            values.put("answer", q.getAnswer());
            values.put("questionStatus", q.getQuestionStatus());
            values.put("answeredAt", q.getAnsweredAt());
            values.put("answeredBy", q.getAnsweredBy());
            return snapshot(values);
        }).toList();
    }
}
