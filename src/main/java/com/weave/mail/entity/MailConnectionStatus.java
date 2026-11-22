package com.weave.mail.entity;

/** Gmail 연결 상태 */
public enum MailConnectionStatus {
    /** 수집 중 */
    ACTIVE,
    /** 사용자가 해제했거나 Google에서 토큰이 폐기됨(invalid_grant) — 재연결 필요 */
    REVOKED,
    /** 동기화 오류가 반복됨 — 확인 필요 */
    ERROR
}
