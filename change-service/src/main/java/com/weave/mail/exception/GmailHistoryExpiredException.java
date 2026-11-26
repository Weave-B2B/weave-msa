package com.weave.mail.exception;

/** startHistoryId가 너무 오래되어 Gmail이 404를 돌려줌. 최근 메일 목록으로 다시 맞춘다 */
public class GmailHistoryExpiredException extends RuntimeException {
    public GmailHistoryExpiredException(String message) {
        super(message);
    }
}
