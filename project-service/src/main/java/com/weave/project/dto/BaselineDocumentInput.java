package com.weave.project.dto;

import com.weave.project.entity.enums.JudgmentRole;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** 기준선에 넣을 문서 버전과 판단 역할 (비우면 BASELINE) */
public record BaselineDocumentInput(
        @NotNull UUID documentVersionId,
        JudgmentRole judgmentRole
) {
    public JudgmentRole roleOrDefault() {
        return judgmentRole == null ? JudgmentRole.BASELINE : judgmentRole;
    }
}
