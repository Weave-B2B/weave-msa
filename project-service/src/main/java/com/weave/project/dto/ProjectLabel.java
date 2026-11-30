package com.weave.project.dto;

import java.util.UUID;

/** 다른 파트 목록 화면에 붙이는 프로젝트 이름·고객사 (#124) */
public record ProjectLabel(UUID projectId, String projectName, String customerName) {
}
