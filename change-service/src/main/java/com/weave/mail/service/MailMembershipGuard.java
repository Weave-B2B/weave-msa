package com.weave.mail.service;

import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.global.exception.BusinessException;
import com.weave.mail.entity.MailConnection;
import java.time.*;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** 회사 나가기·탈퇴 후에는 Gmail을 읽거나 watch를 갱신하기 전에 중단한다. */
@Component
public class MailMembershipGuard {
    private final ChangeIdentityGateway identity;
    private final Clock clock;
    public MailMembershipGuard(ChangeIdentityGateway identity, Clock clock) {this.identity=identity;this.clock=clock;}
    public void requireActive(UUID companyMemberId) {identity.getProjectIdsOf(companyMemberId);}
    public boolean allow(MailConnection connection) {
        try {requireActive(connection.getCompanyMemberId());return true;}
        catch(BusinessException error) {
            int status=error.getErrorCode().getStatus().value();
            if(status!=403 && status!=404)throw error; // identity 장애 때도 외부 메일은 읽지 않는다.
            connection.revokeForInactiveMember(OffsetDateTime.now(clock));return false;
        }
    }
}
