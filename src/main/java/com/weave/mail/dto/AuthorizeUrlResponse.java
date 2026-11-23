package com.weave.mail.dto;

/** Gmail 연결 시작: 프론트가 이 주소로 이동시킨다 */
public record AuthorizeUrlResponse(String authorizeUrl) {
}
