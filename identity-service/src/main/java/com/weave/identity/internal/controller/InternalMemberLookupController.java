package com.weave.identity.internal.controller;

import com.weave.global.auth.MemberLookup;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.UUID;
import com.weave.identity.internal.service.MemberLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/auth/members")
@RequiredArgsConstructor
public class InternalMemberLookupController {
    private final MemberLookupService service;

    @GetMapping
    public Response find(@RequestParam String userId, @RequestParam String sessionId, @RequestParam String companyId) {
        try {
            return Response.from(service.find(UUID.fromString(userId.trim()), UUID.fromString(sessionId.trim()), UUID.fromString(companyId.trim())));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "userId, sessionId, companyId는 UUID 형식이어야 합니다.");
        }
    }

    record Response(String status, UUID companyMemberId, com.weave.global.auth.CompanyRole companyRole) {
        static Response from(MemberLookup.MemberLookupResult result) {
            return new Response(result.status().name(), result.companyMemberId(), result.companyRole());
        }
    }
}
