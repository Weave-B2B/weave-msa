package com.weave.project.dto;

import java.util.List;

/** 홈 "고객사" 필터 목록 — 조회 범위 안 프로젝트의 고객사 (이름순, 프로젝트 수 포함) */
public record CustomerListResponse(List<Customer> customers) {
    public record Customer(String customerName, long projectCount) {
    }
}
