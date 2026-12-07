package com.weave.common.service;

import com.weave.common.dto.*;
import com.weave.common.entity.*;
import com.weave.common.exception.*;
import com.weave.common.repository.*;
import com.weave.common.security.*;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountDepartureService {
    private final AppUserRepository users;
    private final CompanyRepository companies;
    private final CompanyMemberRepository members;
    private final ProjectMemberRepository projects;
    private final AuthSessionRepository sessions;
    private final PasswordResetTokenRepository resetTokens;
    private final EmailVerificationRepository emailVerifications;
    private final CompanyMemberEmailVerificationRepository companyVerifications;
    private final PasswordEncoder passwords;
    private final GoogleIdTokenVerifierService google;
    private final AuditEventService audit;
    private final Clock clock;
    public AccountDepartureService(AppUserRepository users, CompanyRepository companies, CompanyMemberRepository members,
            ProjectMemberRepository projects, AuthSessionRepository sessions, PasswordResetTokenRepository resetTokens,
            EmailVerificationRepository emailVerifications, CompanyMemberEmailVerificationRepository companyVerifications,
            PasswordEncoder passwords, GoogleIdTokenVerifierService google, AuditEventService audit, Clock clock) {
        this.users=users;this.companies=companies;this.members=members;this.projects=projects;this.sessions=sessions;
        this.resetTokens=resetTokens;this.emailVerifications=emailVerifications;this.companyVerifications=companyVerifications;
        this.passwords=passwords;this.google=google;this.audit=audit;this.clock=clock;
    }
    @Transactional(readOnly=true)
    public AccountDepartureOptions options(UUID userId) {
        AppUser user = activeUser(userId, false);
        var memberships = members.findAllByUser_UserId(userId).stream().filter(member -> !member.hasLeft()).map(member -> {
            UUID companyId = member.getCompany().getCompanyId();
            var all = members.findAllByCompany_CompanyId(companyId);
            boolean lastOwner = CompanyOwnershipPolicy.isLastOwner(member, all);
            var targets = CompanyOwnershipPolicy.isActiveOwner(member) ? all.stream()
                    .filter(other -> !other.getCompanyMemberId().equals(member.getCompanyMemberId()))
                    .filter(other -> "ACTIVE".equalsIgnoreCase(other.getMemberStatus()) && other.getUser()!=null && !other.getUser().isWithdrawn())
                    .map(other -> new AccountDepartureOptions.TransferTarget(other.getCompanyMemberId(), other.getMemberName())).toList()
                    : List.<AccountDepartureOptions.TransferTarget>of();
            return new AccountDepartureOptions.Membership(companyId, member.getCompany().getCompanyName(), member.getCompanyMemberId(), member.getMemberRole(), lastOwner, !lastOwner, targets);
        }).sorted(Comparator.comparing(AccountDepartureOptions.Membership::companyName)).toList();
        return new AccountDepartureOptions(user.hasPasswordCredential(), !user.hasPasswordCredential() && user.getAuthSubject().startsWith("google:"),
                memberships.stream().noneMatch(AccountDepartureOptions.Membership::lastOwner), memberships);
    }
    @Transactional
    public void leaveCompany(UUID userId, UUID companyId, AccountDepartureRequest proof) {
        authenticate(userId, proof, "LEAVE_COMPANY");
        lockCompany(companyId);
        var own = members.findAllByCompany_CompanyIdAndUser_UserId(companyId, userId);
        if (own.isEmpty()) throw new BusinessException(CommonErrorCode.COMPANY_ACCESS_DENIED);
        for (var member : own) CompanyOwnershipPolicy.requireAnotherOwner(member, members.findAllByCompany_CompanyId(companyId));
        for (var member : own) if (!member.hasLeft()) {
            removeProjects(member);
            member.leave();
            audit.record(userId,member.getCompanyMemberId(),companyId,null,"COMPANY_MEMBER_LEFT","COMPANY_MEMBER",member.getCompanyMemberId(),Map.of("formerRole",member.getMemberRole()));
        }
    }
    @Transactional
    public void transferOwnership(UUID userId, UUID companyId, OwnershipTransferRequest request) {
        authenticate(userId, request.proof(), "TRANSFER_OWNERSHIP");
        lockCompany(companyId);
        var actor=members.findAllByCompany_CompanyIdAndUser_UserId(companyId,userId).stream()
                .filter(CompanyOwnershipPolicy::isActiveOwner).findFirst()
                .orElseThrow(()->new BusinessException(CommonErrorCode.COMPANY_MEMBER_ROLE_ASSIGNMENT_FORBIDDEN));
        var target=members.findByCompanyMemberIdAndCompany_CompanyId(request.targetCompanyMemberId(),companyId)
                .filter(m->!m.getCompanyMemberId().equals(actor.getCompanyMemberId()))
                .filter(m->"ACTIVE".equalsIgnoreCase(m.getMemberStatus()) && m.getUser()!=null && !m.getUser().isWithdrawn())
                .orElseThrow(()->new BusinessException(CommonErrorCode.COMPANY_OWNERSHIP_TRANSFER_INVALID));
        target.updateMembership("OWNER",true,null);
        actor.updateMembership("ADMIN",null,null);
        audit.record(userId,actor.getCompanyMemberId(),companyId,null,"COMPANY_OWNERSHIP_TRANSFERRED","COMPANY",companyId,
                Map.of("previousOwnerMemberId",actor.getCompanyMemberId(),"newOwnerMemberId",target.getCompanyMemberId()));
    }
    @Transactional
    public void withdraw(UUID userId, AccountDepartureRequest proof) {
        AppUser user=authenticate(userId,proof,"WITHDRAW_ACCOUNT");
        String email=user.getEmail();
        // 사용자 → 회사 ID 순으로 잠가 여러 회사에 대한 동시 탈퇴의 잠금 순서를 통일한다.
        members.findDepartureCompanyIds(userId,email).stream().sorted().forEach(this::lockCompany);
        Map<UUID,CompanyMember> owned=new LinkedHashMap<>();
        members.findAllByUser_UserId(userId).forEach(m->owned.put(m.getCompanyMemberId(),m));
        members.findAllByUserIsNullAndMemberEmailIgnoreCase(email).stream().filter(CompanyMember::isInvited)
                .forEach(m->owned.put(m.getCompanyMemberId(),m));
        // 모든 회사의 소유권을 먼저 확인해 일부 회사만 나간 상태를 남기지 않는다.
        for(var member:owned.values()) CompanyOwnershipPolicy.requireAnotherOwner(member,members.findAllByCompany_CompanyId(member.getCompany().getCompanyId()));
        for(var member:owned.values()) {removeProjects(member);member.anonymizeWithdrawnAccount();}
        companyVerifications.deleteAllById(owned.keySet());
        var now=OffsetDateTime.now(clock);
        var resets=resetTokens.findAllByUserIdAndUsedAtIsNull(userId);resets.forEach(t->t.markUsed(now));resetTokens.saveAll(resets);
        var verifications=emailVerifications.findAllByEmailIgnoreCase(email);verifications.forEach(v->v.consume(now));emailVerifications.saveAll(verifications);
        var allSessions=sessions.findAllByUserId(userId);allSessions.forEach(s->{s.revoke();s.anonymizeUserEmail();});sessions.saveAll(allSessions);
        user.withdraw();
        // 공통 감사 테이블은 회사 ID가 필수다. 소속 회사별로 기록하고, 무소속 계정은 탈퇴된 사용자 행으로 남긴다.
        for (var member : owned.values()) audit.record(userId,member.getCompanyMemberId(),member.getCompany().getCompanyId(),null,
                "ACCOUNT_WITHDRAWN","APP_USER",userId,Map.of("membershipCount",owned.size()));
        users.flush();
    }
    private void removeProjects(CompanyMember member) {
        var active=projects.findAllByCompanyMember_CompanyMemberIdAndRemovedAtIsNull(member.getCompanyMemberId());
        active.forEach(p->p.remove(member.getCompanyMemberId()));projects.saveAll(active);
    }
    private AppUser authenticate(UUID userId, AccountDepartureRequest proof, String confirmation) {
        if(proof==null || !confirmation.equals(proof.confirmation()) || !proof.isSingleCredentialProvided())
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        if(userId==null)throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        VerifiedGoogleIdentity identity=proof.idToken()!=null && !proof.idToken().isBlank()?google.verify(proof.idToken()):null;
        AppUser user=activeUser(userId,true);
        if(user.hasPasswordCredential()) {
            if(proof.currentPassword()==null || proof.currentPassword().getBytes(StandardCharsets.UTF_8).length>72)
                throw new BusinessException(CommonErrorCode.AUTH_REAUTHENTICATION_REQUIRED);
            if(!passwords.matches(proof.currentPassword(),user.getPasswordHash()))throw new BusinessException(PasswordChangeErrorCode.PASSWORD_CURRENT_INVALID);
        } else if(identity==null) throw new BusinessException(CommonErrorCode.AUTH_REAUTHENTICATION_REQUIRED);
        else if(!("google:"+identity.subject()).equals(user.getAuthSubject()))throw new BusinessException(CommonErrorCode.AUTH_GOOGLE_REAUTH_MISMATCH);
        return user;
    }
    private AppUser activeUser(UUID userId, boolean lock) {
        if(userId==null)throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        var user=(lock?users.findForCredentialUpdate(userId):users.findById(userId))
                .orElseThrow(()->new BusinessException(CommonErrorCode.AUTH_USER_NOT_FOUND));
        if(user.isWithdrawn())throw new BusinessException(CommonErrorCode.AUTH_ACCOUNT_WITHDRAWN);
        return user;
    }
    private void lockCompany(UUID id) {
        companies.findForMembershipChange(id).orElseThrow(()->new BusinessException(CommonErrorCode.COMPANY_NOT_FOUND));
    }
}
