package com.weave.changerequest.repository;

/**
 * 요청 종류 판정 (#147). 메일 분류를 넓히면서 문의·일정 메일도 요청으로 만들어지므로 "변경요청"과 나눠 센다.
 * 현재 검토 버전의 살아 있는 항목 중 변경·결함·문제 제보·견적 요청(intent 없는 이전 항목은 function)이 하나라도 있으면 변경요청,
 * 없으면 문의·일정. 항목이 아직 없으면(분석 전) 메일 수집 분류로 판단한다(INQUIRY·SCHEDULE만 문의·일정, 수동 등록은 변경요청).
 * 네이티브 쿼리 조건이며 cr은 change_request 별칭이다.
 */
public final class RequestKindSql {

    public static final String CHANGE = "CHANGE";
    public static final String INQUIRY = "INQUIRY";

    public static final String IS_CHANGE = """
            (EXISTS (SELECT 1 FROM request_item rk
                     WHERE rk.review_version_id = cr.review_version_id AND rk.retired_at IS NULL
                       AND (rk.intent IN ('change_request', 'defect', 'issue_report', 'estimate_request')
                            OR (rk.intent IS NULL AND lower(rk.item_type) = 'function')))
              OR (NOT EXISTS (SELECT 1 FROM request_item rk
                              WHERE rk.review_version_id = cr.review_version_id AND rk.retired_at IS NULL)
                  AND (cr.intake_intent IS NULL OR cr.intake_intent NOT IN ('INQUIRY', 'SCHEDULE'))))
            """;

    private RequestKindSql() {
    }
}
