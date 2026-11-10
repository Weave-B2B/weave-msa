package com.weave.common.dto;

/** G-05: refresh-cookie 기반으로 재발급한 Weave access token. */
public record AccessTokenResponse(String accessToken, String tokenType, long expiresInSeconds) { }
