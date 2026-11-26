package com.weave.identity.internal.service;

import com.weave.common.entity.AuthSession;
import com.weave.common.repository.AuthSessionRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.identity.internal.CompanyRoleMapper;
import com.weave.global.auth.MemberLookup;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MemberLookupService {
    private final AuthSessionRepository sessions;
    private final CompanyMemberRepository members;

    public MemberLookup.MemberLookupResult find(UUID userId, UUID sessionId, UUID companyId) {
        AuthSession session = sessions.findById(sessionId).orElse(null);
        if (session == null || !userId.equals(session.getUserId()) || !session.isActiveAt(OffsetDateTime.now(ZoneOffset.UTC)))
            return MemberLookup.MemberLookupResult.inactiveSession();
        return members.findAllByCompany_CompanyIdAndUser_UserIdAndMemberStatusIgnoreCase(companyId, userId, "ACTIVE")
                .stream().findFirst().map(member -> {
                    var role = CompanyRoleMapper.map(member.getMemberRole());
                    return role == null ? MemberLookup.MemberLookupResult.notMember()
                            : new MemberLookup.MemberLookupResult(member.getCompanyMemberId(), role);
                }).orElseGet(MemberLookup.MemberLookupResult::notMember);
    }
}
