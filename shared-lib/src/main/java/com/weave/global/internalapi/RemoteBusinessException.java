package com.weave.global.internalapi;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** 원격 서비스가 반환한 업무 오류를 그대로 전달한다. */
@Getter
public class RemoteBusinessException extends BusinessException {
    private final HttpStatusCode status;

    public RemoteBusinessException(HttpStatusCode status, String code, String message, boolean retryable) {
        super(new RemoteErrorCode(status, code, message, retryable).errorCode(), message);
        this.status = status;
    }

    public HttpStatusCode getStatus() {
        return status;
    }

    private static final class RemoteErrorCode {
        private final HttpStatusCode status;
        private final String code;
        private final String message;
        private final boolean retryable;

        private RemoteErrorCode(HttpStatusCode status, String code, String message, boolean retryable) {
            this.status = status;
            this.code = code;
            this.message = message;
            this.retryable = retryable;
        }

        private ErrorCode errorCode() {
            return new ErrorCode() {
                @Override
                public HttpStatus getStatus() {
                    return HttpStatus.resolve(status.value()) != null
                            ? HttpStatus.resolve(status.value())
                            : HttpStatus.INTERNAL_SERVER_ERROR;
                }

                @Override
                public String getCode() {
                    return code;
                }

                @Override
                public String getMessage() {
                    return message;
                }

                @Override
                public boolean isRetryable() {
                    return retryable;
                }
            };
        }
    }
}
