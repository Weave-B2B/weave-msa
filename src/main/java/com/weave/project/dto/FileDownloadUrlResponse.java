package com.weave.project.dto;

import java.time.Instant;

/** A-10 응답 */
public record FileDownloadUrlResponse(String downloadUrl, String originalFilename, String mimeType, Instant expiresAt) {
}
