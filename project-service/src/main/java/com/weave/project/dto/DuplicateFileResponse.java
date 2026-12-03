package com.weave.project.dto;

/** 같은 내용의 파일이 이미 있는지 (등록 전 확인) */
public record DuplicateFileResponse(boolean duplicate, String message) {
}
