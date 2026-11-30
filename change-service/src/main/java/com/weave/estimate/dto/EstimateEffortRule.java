package com.weave.estimate.dto;

/** 공수 산정에 사용한 규칙의 식별 정보. 담당자 수정 후에도 원래 산정 근거로 보존한다. */
public record EstimateEffortRule(String kind, String id, String version) {}
