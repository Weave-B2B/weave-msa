package com.weave.global.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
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
 * 예외 → 공통 오류 응답 {code, message, retryable} 변환.
 *
 * <p>규칙
 * <ul>
 *   <li>HTTP 상태 코드는 여기 직접 적지 않고 항상 {@link ErrorCode#getStatus()}를 따른다 (정의 한 곳에서만 관리).</li>
 *   <li>클라이언트 입력 오류(형식·타입·검증·누락)는 모두 {@link GlobalErrorCode#INVALID_INPUT} (400)으로 보낸다.
 *       무엇이 틀렸는지는 message("필드명: 오류 내용")로 알려준다.</li>
 *   <li>처리하지 못한 예외만 500으로 보낸다.</li>
 * </ul>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 각 파트의 업무 오류 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException e) {
        return toResponse(e.getErrorCode(), e.getMessage());
    }

    /** @Valid Body 검증 실패 → "필드명: 오류 내용" */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .orElse(GlobalErrorCode.INVALID_INPUT.getMessage());
        return invalidInput(message);
    }

    /** 깨진 JSON, 본문 없음, enum에 없는 값, 본문의 UUID·날짜 형식 오류 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadable(HttpMessageNotReadableException e) {
        if (e.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            String field = mapping.getPath().stream()
                    .map(ref -> ref.getFieldName() != null ? ref.getFieldName() : "[" + ref.getIndex() + "]")
                    .collect(Collectors.joining(".")).replace(".[", "[");
            String reason = mapping instanceof InvalidFormatException
                    ? "허용되지 않는 값이거나 형식이 올바르지 않습니다."
                    : "형식이 올바르지 않습니다.";
            return invalidInput(field + ": " + reason);
        }
        return invalidInput("요청 값의 형식 또는 Enum 값이 올바르지 않습니다.");
    }

    /** 경로·쿼리 값 타입 오류 (예: /projects/abc 처럼 UUID 자리에 다른 값) */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return invalidInput(e.getName() + ": 형식이 올바르지 않습니다.");
    }

    /** 필수 쿼리 파라미터 누락 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> handleMissingParameter(MissingServletRequestParameterException e) {
        return invalidInput(e.getParameterName() + ": 필수 값입니다.");
    }

    /** 필수 헤더 누락 */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ErrorResponse> handleMissingHeader(MissingRequestHeaderException e) {
        return invalidInput(e.getHeaderName() + ": 필수 헤더입니다.");
    }

    /** 경로·쿼리 파라미터에 건 @Min, @Size 등 검증 실패 */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ErrorResponse> handleMethodValidation(HandlerMethodValidationException e) {
        String message = e.getParameterValidationResults().stream()
                .findFirst()
                .map(r -> r.getMethodParameter().getParameterName() + ": "
                        + r.getResolvableErrors().stream()
                                .findFirst()
                                .map(err -> err.getDefaultMessage())
                                .orElse("올바르지 않은 값입니다."))
                .orElse(GlobalErrorCode.INVALID_INPUT.getMessage());
        return invalidInput(message);
    }

    /** 없는 URL (정적 리소스 매핑이 있으면 NoResourceFound, 없으면 NoHandlerFound) */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ErrorResponse> handleNoResource(Exception e) {
        return toResponse(GlobalErrorCode.NOT_FOUND, GlobalErrorCode.NOT_FOUND.getMessage());
    }

    /** 지원하지 않는 HTTP 메서드 (예: GET 전용 경로에 POST) */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return toResponse(GlobalErrorCode.METHOD_NOT_ALLOWED, e.getMethod() + " 메서드는 지원하지 않습니다.");
    }

    /** Content-Type이 application/json이 아님 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException e) {
        return toResponse(GlobalErrorCode.UNSUPPORTED_MEDIA_TYPE, GlobalErrorCode.UNSUPPORTED_MEDIA_TYPE.getMessage());
    }

    /** 위에서 처리하지 못한 예외만 500 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnknown(Exception e) {
        log.error("Unhandled exception", e);
        return toResponse(GlobalErrorCode.INTERNAL_ERROR, GlobalErrorCode.INTERNAL_ERROR.getMessage());
    }

    private ResponseEntity<ErrorResponse> invalidInput(String message) {
        return toResponse(GlobalErrorCode.INVALID_INPUT, message);
    }

    /** 상태 코드는 항상 오류 코드 정의를 따른다 */
    private ResponseEntity<ErrorResponse> toResponse(ErrorCode code, String message) {
        return ResponseEntity.status(code.getStatus()).body(ErrorResponse.of(code, message));
    }
}
