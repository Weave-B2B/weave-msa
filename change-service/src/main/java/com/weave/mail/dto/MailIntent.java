package com.weave.mail.dto;

/**
 * 수집 메일 의도 분류 결과 (#85). ai-agent POST /internal/v1/mail-intents 응답.
 *
 * @param intent         CHANGE_REQUEST · INQUIRY · SCHEDULE · ACKNOWLEDGEMENT · OTHER. 분류 실패면 null
 * @param reviewRequired 확신이 낮거나 분류 실패 — 사람이 판단
 */
public record MailIntent(String intent, Double confidence, String reason, boolean reviewRequired, String maskingStatus,
                         String maskedBody) {

    public MailIntent(String intent, Double confidence, String reason, boolean reviewRequired, String maskingStatus) {
        this(intent, confidence, reason, reviewRequired, maskingStatus, null);
    }

    @Override
    public String toString() {
        return "MailIntent[maskingStatus=" + maskingStatus + ", reviewRequired=" + reviewRequired + "]";
    }

    public MailIntent(String intent, Double confidence, String reason, boolean reviewRequired) {
        this(intent, confidence, reason, reviewRequired, null);
    }

    /** 자동 발송·대량 메일: 모델을 부르지 않고 제외 */
    public static MailIntent automated() {
        return new MailIntent("OTHER", 1.0, "자동 발송 메일", false);
    }

    /** 분류 실패: 수집은 계속하고 사람이 판단 */
    public static MailIntent failed(String reason) {
        return new MailIntent(null, null, reason, true);
    }
}
