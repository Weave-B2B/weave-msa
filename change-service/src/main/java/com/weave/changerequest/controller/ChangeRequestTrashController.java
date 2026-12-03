package com.weave.changerequest.controller;

import com.weave.changerequest.dto.ChangeRequestTrashResponse;
import com.weave.changerequest.service.ChangeRequestTrashService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** 변경 요청 휴지통 — 삭제(휴지통으로 이동)·목록·복원·완전 삭제 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests")
@RequiredArgsConstructor
public class ChangeRequestTrashController {

    private final ChangeRequestTrashService trashService;

    /** 휴지통 — 삭제한 변경 요청 */
    @GetMapping("/trash")
    public List<ChangeRequestTrashResponse> trash(@PathVariable UUID projectId,
                                                  @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        return trashService.listTrash(projectId, requireActor(actor));
    }

    /** 휴지통에서 복원 */
    @PostMapping("/{changeRequestId}/restore")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                        @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        trashService.restore(projectId, changeRequestId, requireActor(actor));
    }

    /** 완전 삭제 (PM·회사 관리자) — 휴지통에 있는 요청만. 제안·합의에 쓰인 요청은 거절 */
    @DeleteMapping("/{changeRequestId}/permanent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void purge(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                      @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        trashService.purge(projectId, changeRequestId, requireActor(actor));
    }

    /** 변경 요청 삭제 (휴지통으로 이동) */
    @DeleteMapping("/{changeRequestId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                       @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        trashService.delete(projectId, changeRequestId, requireActor(actor));
    }

    private static UUID requireActor(UUID actor) {
        if (actor == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return actor;
    }
}
