package com.weave.changerequest.controller;

import com.weave.changerequest.service.ChangeRequestFavoriteService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** 변경 요청 즐겨찾기 (로그인 사용자 본인 기준) */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/change-requests/{changeRequestId}/favorite")
@RequiredArgsConstructor
public class ChangeRequestFavoriteController {

    private final ChangeRequestFavoriteService favoriteService;

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                    @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        favoriteService.setFavorite(projectId, changeRequestId, requireActor(actor), true);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID projectId, @PathVariable UUID changeRequestId,
                       @RequestAttribute(value = "authenticatedCompanyMemberId", required = false) UUID actor) {
        favoriteService.setFavorite(projectId, changeRequestId, requireActor(actor), false);
    }

    private static UUID requireActor(UUID actor) {
        if (actor == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        return actor;
    }
}
