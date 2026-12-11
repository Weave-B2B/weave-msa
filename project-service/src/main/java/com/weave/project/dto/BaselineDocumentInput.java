package com.weave.project.dto;

import com.weave.project.entity.enums.JudgmentRole;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** 기준선에 넣을 문서 버전과 판단 역할 (비우면 BASELINE) */
public record BaselineDocumentInput(
        @NotNull UUID documentVersionId,
        JudgmentRole judgmentRole,
        /** 이 문서를 넣은 근거 한 줄 (기준선 AI 추천). 비우면 남기지 않는다 */
        @jakarta.validation.constraints.Size(max = 500) String selectionReason
) {
    public BaselineDocumentInput(UUID documentVersionId, JudgmentRole judgmentRole) {
        this(documentVersionId, judgmentRole, null);
    }

    public JudgmentRole roleOrDefault() {
        return judgmentRole == null ? JudgmentRole.BASELINE : judgmentRole;
    }
}
