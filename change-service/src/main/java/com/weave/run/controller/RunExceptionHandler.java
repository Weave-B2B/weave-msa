package com.weave.run.controller;

import com.weave.run.dto.RunDtos.RunErrorResponse;
import com.weave.run.exception.RunStateException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** revision 충돌 시 expected/actual revision을 담은 오류 본문을 내려준다(나머지 오류는 전역 핸들러가 처리). */
@RestControllerAdvice(assignableTypes = InternalRunController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RunExceptionHandler {

    @ExceptionHandler(RunStateException.class)
    public ResponseEntity<RunErrorResponse> handle(RunStateException e) {
        var code = e.getErrorCode();
        return ResponseEntity.status(code.getStatus()).body(new RunErrorResponse(
                code.getCode(), e.getMessage(), code.isRetryable(),
                e.getExpectedStateRevision(), e.getActualStateRevision()));
    }
}
