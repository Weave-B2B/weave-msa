package com.weave.estimate.controller;

import com.weave.estimate.dto.CalculationDtos.CalculationRequest;
import com.weave.estimate.dto.CalculationDtos.CalculationResponse;
import com.weave.estimate.service.EstimateCalculationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI Server 전용 내부 API — 계산식 v1 공식 계산기.
 * Agent3는 작업·직군·공수·담당자만 제안하고 금액·부가세·소요 영업일·완료일·일정 영향은 여기서 계산한다.
 * 서비스 토큰(X-Internal-Token)으로 인증한다(/internal/** 인터셉터). 상태를 저장하지 않는다.
 */
@RestController
@RequestMapping("/internal/v1/estimates")
@RequiredArgsConstructor
public class InternalEstimateCalculationController {

    private final EstimateCalculationService calculationService;

    @org.springframework.web.bind.annotation.GetMapping("/policy")
    public java.util.Map<String,String> policy() {
        return java.util.Map.of("policy_hash", com.weave.estimate.calc.CalculationFingerprint.hash(calculationService.policy()));
    }

    @PostMapping("/calculations")
    public CalculationResponse calculate(@RequestBody CalculationRequest request) {
        return calculationService.calculate(request);
    }

    @PostMapping("/labor-totals")
    public Object laborTotals(@RequestBody CalculationRequest request) {
        return calculationService.laborTotals(request);
    }

    /** 일정 계산(schedule-v1): 엑셀의 기존 작업·담당자·근무일과 변경 작업으로 완료일·일정 영향을 계산한다. */
    @PostMapping("/schedules")
    public com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult schedule(
            @RequestBody com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest request) {
        return calculationService.schedule(request);
    }

    @PostMapping("/schedules/validations")
    public com.weave.estimate.dto.CalculationDtos.ValidationResponse validateSchedule(
            @RequestBody com.fasterxml.jackson.databind.JsonNode plan) {
        return calculationService.validateSchedule(plan);
    }

    @PostMapping("/validations")
    public com.weave.estimate.dto.CalculationDtos.ValidationResponse validate(
            @RequestBody com.weave.estimate.dto.CalculationDtos.ValidationRequest request) {
        return calculationService.validate(request);
    }
}
