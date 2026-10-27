package com.weave.global.exception;

import org.springframework.http.HttpStatus;

/**
 * 모든 오류 코드 enum이 구현하는 공통 계약 (M-42: 오류 코드, 메시지, 재시도 가능 여부).
 *
 * <ul>
 *   <li>어느 파트에도 속하지 않는 오류 → {@link GlobalErrorCode} (GLOBAL_)</li>
 *   <li>파트 업무 규칙에서 나오는 오류 → 각 파트의 {@code <module>/exception/XxxErrorCode}</li>
 * </ul>
 * 코드 형식: {@code 파트접두어_상수이름} — 의미로 구분 (예: GLOBAL_NOT_FOUND, COMMON_MEMBER_NOT_FOUND).
 * HTTP 상태는 응답 상태 줄에 이미 있으므로 code에 넣지 않는다. 규칙은 ErrorCodeConventionTest가 검사한다.
 */
public interface ErrorCode {

    HttpStatus getStatus();

    String getCode();

    String getMessage();

    boolean isRetryable();
}
