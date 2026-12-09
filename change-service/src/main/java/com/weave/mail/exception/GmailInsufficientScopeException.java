package com.weave.mail.exception;

/**
 * Gmail API가 403(insufficientPermissions)을 반환해 발송/초안 권한 재동의가 필요한 경우.
 */
public class GmailInsufficientScopeException extends GmailApiException {
    public GmailInsufficientScopeException(String message, Throwable cause) {
        super(message, cause);
    }
}
