package com.weave.project.dto;

import com.weave.project.entity.enums.FilePurpose;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A-08 업로드 URL 발급 */
public record FileUploadUrlRequest(
        @NotBlank @Size(max = 500) String originalFilename,
        @NotBlank @Size(max = 100) String mimeType,
        @NotNull @Min(1) @Max(52_428_800L) Long sizeBytes,
        @NotNull @Pattern(regexp = "^[0-9a-f]{64}$", message = "소문자 hex 64자리여야 합니다.") String sha256,
        @NotNull FilePurpose filePurpose
) {
    /** 50MB */
    public static final long MAX_SIZE_BYTES = 52_428_800L;
}
