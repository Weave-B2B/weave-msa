package com.weave.common.dto;

/** 인증번호 확인 결과. verificationToken을 가입 요청(POST /api/v1/auth/register)에 함께 보낸다 */
public record EmailVerificationConfirmResponse(String verificationToken, long expiresInSeconds) { }
