package com.weave.project.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** A-08 응답 — uploadUrl로 method/requiredHeaders 그대로 PUT 하면 된다 */
public record FileUploadUrlResponse(
        UUID fileObjectId,
        String uploadUrl,
        String method,
        Map<String, String> requiredHeaders,
        Instant expiresAt
) {
}
