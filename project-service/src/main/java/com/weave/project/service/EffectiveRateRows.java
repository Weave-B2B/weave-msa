package com.weave.project.service;

import com.weave.project.dto.RateCardResponse.RoleRateResponse;
import com.weave.project.dto.RateGrade;
import com.weave.project.entity.enums.JobRoleCode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 직군·등급이 정확히 일치할 때만 프로젝트 특약이 조직 표준을 덮는다. */
final class EffectiveRateRows {
    enum Source { ORGANIZATION, PROJECT }
    record Key(JobRoleCode role, RateGrade grade) { }
    record Row(RoleRateResponse rate, Source source) { }

    static List<Row> merge(List<RoleRateResponse> standard, List<RoleRateResponse> overrides) {
        Map<Key, Row> result = new HashMap<>();
        add(result, standard, Source.ORGANIZATION);
        add(result, overrides, Source.PROJECT);
        return result.values().stream()
                .sorted(Comparator.comparing((Row row) -> row.rate().jobRoleCode())
                        .thenComparing(row -> row.rate().grade()))
                .toList();
    }

    private static void add(Map<Key, Row> target, List<RoleRateResponse> rows, Source source) {
        Map<Key, Row> batch = new HashMap<>();
        for (RoleRateResponse row : Objects.requireNonNull(rows)) {
            Key key = new Key(Objects.requireNonNull(row.jobRoleCode()), Objects.requireNonNull(row.grade()));
            if (batch.putIfAbsent(key, new Row(row, source)) != null) {
                throw new IllegalArgumentException("같은 직군·등급의 단가가 중복되었습니다.");
            }
        }
        target.putAll(batch);
    }

    private EffectiveRateRows() { }
}
