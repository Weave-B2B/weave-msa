package com.weave.project.dto;

import com.weave.project.entity.enums.JudgmentRole;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * A-12·A-13 기준선 변경 옵션 — 문서를 등록하면서 새 기준선(#N+1 = 현재 기준선 문서 + 이 버전)도 만든다.
 * 같은 문서의 이전 버전은 이 버전으로 바뀐다. 여러 파일을 한 번에 올리는 화면은 옵션 없이 등록한 뒤
 * A-18 또는 "현재 기준에 문서 추가" API를 한 번 부른다 (파일마다 기준선이 올라가지 않게).
 *
 * @param judgmentRole          판단 역할 (비우면 BASELINE)
 * @param baselineEffectiveDate 기준 적용일 (비우면 오늘)
 * @param changeReason          변경 사유 (선택)
 */
public record BaselineApplyRequest(
        JudgmentRole judgmentRole,
        LocalDate baselineEffectiveDate,
        @Size(max = 2000) String changeReason
) {
    public JudgmentRole roleOrDefault() {
        return judgmentRole == null ? JudgmentRole.BASELINE : judgmentRole;
    }
}
