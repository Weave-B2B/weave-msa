package com.weave.mail.exception;

/** Gmail·OAuth 서버 호출 실패 (네트워크, 5xx 등). 다음 동기화에서 다시 시도한다 */
public class GmailApiException extends RuntimeException {
    public GmailApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
