package com.weave.mail.exception;

/** refresh token이 폐기됨(invalid_grant). 연결을 REVOKED로 바꾸고 재연결을 안내한다 */
public class GmailTokenRevokedException extends RuntimeException {
    public GmailTokenRevokedException(String message) {
        super(message);
    }
}
