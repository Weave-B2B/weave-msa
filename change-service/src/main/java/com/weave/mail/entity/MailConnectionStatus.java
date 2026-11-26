package com.weave.mail.entity;

/** Gmail 연결 상태 */
public enum MailConnectionStatus {
    /** 수집 중 */
    ACTIVE,
    /** 사용자가 직접 해제함 */
    REVOKED,
    /** Google에서 토큰이 만료·폐기됨(invalid_grant). Testing 앱은 7일마다 발생 — 재연결 필요 */
    EXPIRED,
    /** 동기화 오류가 반복됨 — 확인 필요 */
    ERROR
}
