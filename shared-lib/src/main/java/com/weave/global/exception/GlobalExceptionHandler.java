package com.weave.global.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import jakarta.persistence.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import com.weave.global.internalapi.RemoteBusinessException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 예외를 공통 오류 응답으로 변환한다.
 *
 * 입력 오류는 GLOBAL_INVALID_INPUT(400),
 * 동시 수정 충돌은 GLOBAL_CONFLICT(409)로 반환한다.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
        if (e instanceof RemoteBusinessException remote) {
            return ResponseEntity.status(remote.getStatus())
                    .body(ErrorResponse.of(e.getErrorCode(), e.getMessage()));
        }
        return toResponse(e.getErrorCode(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(
            MethodArgumentNotValidException e
    ) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .orElse(GlobalErrorCode.INVALID_INPUT.getMessage());

        return invalidInput(message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable(
            HttpMessageNotReadableException e
    ) {
        if (e.getCause() instanceof JsonMappingException mapping
                && !mapping.getPath().isEmpty()) {
            String field = mapping.getPath().stream()
                    .map(ref -> ref.getFieldName() != null
                            ? ref.getFieldName()
                            : "[" + ref.getIndex() + "]")
                    .collect(Collectors.joining("."))
                    .replace(".[", "[");

            String reason = mapping instanceof InvalidFormatException
                    ? "허용되지 않는 값이거나 형식이 올바르지 않습니다."
                    : "형식이 올바르지 않습니다.";

            return invalidInput(field + ": " + reason);
        }

        return invalidInput(
                "요청 값의 형식 또는 Enum 값이 올바르지 않습니다."
        );
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException e
    ) {
        return invalidInput(e.getName() + ": 형식이 올바르지 않습니다.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParameter(
            MissingServletRequestParameterException e
    ) {
        return invalidInput(e.getParameterName() + ": 필수 값입니다.");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(
            MissingRequestHeaderException e
    ) {
        return invalidInput(e.getHeaderName() + ": 필수 헤더입니다.");
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleMethodValidation(
            HandlerMethodValidationException e
    ) {
        String message = e.getParameterValidationResults().stream()
                .findFirst()
                .map(result ->
                        result.getMethodParameter().getParameterName() + ": "
                                + result.getResolvableErrors().stream()
                                .findFirst()
                                .map(error -> error.getDefaultMessage())
                                .orElse("올바르지 않은 값입니다."))
                .orElse(GlobalErrorCode.INVALID_INPUT.getMessage());

        return invalidInput(message);
    }

    @ExceptionHandler({
            NoResourceFoundException.class,
            NoHandlerFoundException.class
    })
    public ResponseEntity<ErrorResponse> handleNoResource(Exception e) {
        return toResponse(
                GlobalErrorCode.NOT_FOUND,
                GlobalErrorCode.NOT_FOUND.getMessage()
        );
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException e
    ) {
        return toResponse(
                GlobalErrorCode.METHOD_NOT_ALLOWED,
                e.getMethod() + " 메서드는 지원하지 않습니다."
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(
            HttpMediaTypeNotSupportedException e
    ) {
        return toResponse(
                GlobalErrorCode.UNSUPPORTED_MEDIA_TYPE,
                GlobalErrorCode.UNSUPPORTED_MEDIA_TYPE.getMessage()
        );
    }

    @ExceptionHandler({
            OptimisticLockingFailureException.class,
            OptimisticLockException.class
    })
    public ResponseEntity<ErrorResponse> handleOptimisticLock(Exception e) {
        return toResponse(
                GlobalErrorCode.CONFLICT,
                "다른 작업에서 데이터가 변경되었습니다. 새로고침 후 다시 시도해 주세요."
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnknown(Exception e) {
        log.error("Unhandled exception", e);

        return toResponse(
                GlobalErrorCode.INTERNAL_ERROR,
                GlobalErrorCode.INTERNAL_ERROR.getMessage()
        );
    }

    private ResponseEntity<ErrorResponse> invalidInput(String message) {
        return toResponse(GlobalErrorCode.INVALID_INPUT, message);
    }

    private ResponseEntity<ErrorResponse> toResponse(
            ErrorCode code,
            String message
    ) {
        return ResponseEntity.status(code.getStatus())
                .body(ErrorResponse.of(code, message));
    }
}
