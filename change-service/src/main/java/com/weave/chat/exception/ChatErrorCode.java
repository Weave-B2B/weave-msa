package com.weave.chat.exception;

import com.weave.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ChatErrorCode implements ErrorCode {

    AI_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "CHAT_AI_UNAVAILABLE", "AI 챗봇 서버와 통신할 수 없습니다.", true),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "CHAT_AI_TIMEOUT", "AI 챗봇 응답 시간이 초과되었습니다.", true),
    IN_PROGRESS(HttpStatus.CONFLICT, "CHAT_IN_PROGRESS", "동일한 질문에 대한 AI 응답을 생성 중입니다. 잠시 후 다시 확인해 주세요.", true),
    CLIENT_MESSAGE_CONFLICT(HttpStatus.CONFLICT, "CHAT_CLIENT_MESSAGE_CONFLICT", "동일한 메시지 ID로 다른 질문을 전송할 수 없습니다.", false);

    private final HttpStatus status;
    private final String code;
    private final String message;
    private final boolean retryable;
}
