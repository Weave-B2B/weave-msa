package com.weave.common.service;
import com.weave.common.dto.CompanyEmailVerificationDtos.*;
import com.weave.common.entity.CompanyMember;
import com.weave.common.entity.CompanyMemberEmailVerification;
import com.weave.common.exception.CompanyVerificationErrorCode;
import com.weave.common.repository.CompanyMemberEmailVerificationRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class CompanyEmailVerificationService {
 private static final SecureRandom RANDOM=new SecureRandom();
 private final CompanyMemberRepository members;
 private final CompanyMemberEmailVerificationRepository verifications;
 private final AuthMailService mail;
 private final Clock clock;
 public CompanyEmailVerificationService(CompanyMemberRepository members,
   CompanyMemberEmailVerificationRepository verifications, AuthMailService mail, Clock clock) {
  this.members=members; this.verifications=verifications; this.mail=mail; this.clock=clock;
 }
 @Transactional(readOnly=true)
 public Status status(CurrentMember actor) {
  var member=member(actor,false);
  return view(member,verifications.findById(member.getCompanyMemberId()).orElse(null));
 }
 @Transactional
 public Status request(CurrentMember actor, Request request) {
  var member=member(actor,true);
  var value=verifications.findById(member.getCompanyMemberId())
    .orElseGet(()->CompanyMemberEmailVerification.create(member));
  var now=OffsetDateTime.now(clock);
  if(!value.canSend(now)) throw new BusinessException(CompanyVerificationErrorCode.COMPANY_EMAIL_SEND_LIMIT);
  String email=request.email().trim().toLowerCase(Locale.ROOT);
  String code="%06d".formatted(RANDOM.nextInt(1_000_000));
  byte[] bytes=new byte[32]; RANDOM.nextBytes(bytes); String salt=HexFormat.of().formatHex(bytes);
  value.issue(request.companyName().trim(),request.name().trim(),email,request.businessRegistrationNumber(),
   hash(member.getCompanyMemberId()+":"+salt+":"+email+":"+code),salt,now);
  verifications.save(value);
  mail.sendCompanyVerificationCode(email,request.name().trim(),code,10);
  return view(member,value);
 }
 @Transactional(noRollbackFor=BusinessException.class)
 public Status confirm(CurrentMember actor, String code) {
  var member=member(actor,true);
  var value=verifications.findById(member.getCompanyMemberId())
    .orElseThrow(()->new BusinessException(CompanyVerificationErrorCode.COMPANY_EMAIL_CODE_EXPIRED));
  var now=OffsetDateTime.now(clock);
  if(!value.canConfirm(now)) throw new BusinessException(CompanyVerificationErrorCode.COMPANY_EMAIL_CODE_EXPIRED);
  String actual=hash(member.getCompanyMemberId()+":"+value.getCodeSalt()+":"+value.getCompanyEmail()+":"+code);
  if(!MessageDigest.isEqual(value.getCodeHash().getBytes(StandardCharsets.UTF_8),actual.getBytes(StandardCharsets.UTF_8))) {
   value.failAttempt(); throw new BusinessException(CompanyVerificationErrorCode.COMPANY_EMAIL_CODE_INVALID);
  }
  value.confirm(now);
  return view(member,value);
 }
 private CompanyMember member(CurrentMember actor, boolean lock) {
  if(actor==null) throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
  var member=(lock ? members.findByCompanyMemberId(actor.companyMemberId()) : members.findById(actor.companyMemberId()))
    .orElseThrow(()->new BusinessException(GlobalErrorCode.FORBIDDEN));
  if(!member.getCompany().getCompanyId().equals(actor.companyId()) || !"ACTIVE".equalsIgnoreCase(member.getMemberStatus())
    || (actor.userId()!=null && (member.getUser()==null || !actor.userId().equals(member.getUser().getUserId()))))
   throw new BusinessException(GlobalErrorCode.FORBIDDEN);
  return member;
 }
 private Status view(CompanyMember member, CompanyMemberEmailVerification value) {
  return new Status(member.getCompanyMemberId(), value!=null && value.getVerifiedAt()!=null,
   value==null?member.getCompany().getCompanyName():value.getCompanyName(),
   value==null?member.getMemberName():value.getApplicantName(),
   value==null?member.getMemberEmail():value.getCompanyEmail(),
   value==null?null:value.getBusinessRegistrationNumber(), value==null?null:value.getVerifiedAt(),
   value==null?null:value.getCodeExpiresAt(), value==null||value.getLastSentAt()==null?null:value.getLastSentAt().plusSeconds(60));
 }
 private static String hash(String value) {
  try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
  catch(java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256을 사용할 수 없습니다.",ex); }
 }
}
