package com.weave.project.dto;

import com.weave.project.entity.enums.UploadStatus;

import java.util.UUID;

/** A-09 응답 */
public record FileCompleteResponse(UUID fileObjectId, UploadStatus uploadStatus) {
}
