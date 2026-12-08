package com.weave.changerequest.controller;

import com.weave.changerequest.service.ChangeRequestIntakeService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 수집 메일 분류 확인 (#85) — 변경요청 아님으로 제외 / 변경요청으로 확정 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/intake")
@RequiredArgsConstructor
public class ChangeRequestIntakeController {

    private final ChangeRequestIntakeService intakeService;

    @PostMapping("/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                        @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        intakeService.dismiss(projectId, changeRequestId, actor);
    }

    @PostMapping("/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                       @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        intakeService.accept(projectId, changeRequestId, actor);
    }
}
