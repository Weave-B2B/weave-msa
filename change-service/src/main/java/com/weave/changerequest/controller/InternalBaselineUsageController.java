package com.weave.changerequest.controller;

import com.weave.changerequest.service.BaselineEvidenceUsage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 프로젝트 서비스 전용: 기준선이 변경 합의·판단 검토의 근거로 쓰였는지 (기준선 삭제 판단) */
@RestController
@RequestMapping("/internal/v1/change-requests")
public class InternalBaselineUsageController {
    private final BaselineEvidenceUsage usage;

    public InternalBaselineUsageController(BaselineEvidenceUsage usage) {
        this.usage = usage;
    }

    @PostMapping("/baseline-evidence-usage")
    public UsedBaselines evidenceUsage(@Valid @RequestBody BaselineIdsRequest request) {
        return new UsedBaselines(usage.usedBaselineIds(request.baselineIds()));
    }

    public record BaselineIdsRequest(@NotNull List<@NotNull UUID> baselineIds) {}
    public record UsedBaselines(Set<UUID> usedBaselineIds) {}
}
