package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.FileCompleteResponse;
import com.weave.project.dto.FileDownloadUrlResponse;
import com.weave.project.dto.FileUploadUrlRequest;
import com.weave.project.dto.FileUploadUrlResponse;
import com.weave.project.service.FileObjectService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A. 파일 (A-08, A-09, A-10)
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/files")
@RequiredArgsConstructor
public class FileController {

    private final FileObjectService fileObjectService;

    /** A-08 업로드 URL 발급 */
    @PostMapping("/upload-url")
    @ResponseStatus(HttpStatus.CREATED)
    public FileUploadUrlResponse issueUploadUrl(@PathVariable UUID projectId, CurrentMember member,
                                                @Valid @RequestBody FileUploadUrlRequest request) {
        return fileObjectService.issueUploadUrl(projectId, member, request);
    }

    /** A-09 업로드 완료 처리 */
    @PostMapping("/{fileObjectId}/complete")
    public FileCompleteResponse complete(@PathVariable UUID projectId, @PathVariable UUID fileObjectId,
                                         CurrentMember member) {
        return fileObjectService.complete(projectId, fileObjectId, member);
    }

    /** A-10 다운로드 URL 발급 */
    @GetMapping("/{fileObjectId}/download-url")
    public FileDownloadUrlResponse issueDownloadUrl(@PathVariable UUID projectId, @PathVariable UUID fileObjectId,
                                                    @RequestParam(defaultValue = "attachment") String disposition,
                                                    CurrentMember member) {
        return fileObjectService.issueDownloadUrl(projectId, fileObjectId, disposition, member);
    }
}
