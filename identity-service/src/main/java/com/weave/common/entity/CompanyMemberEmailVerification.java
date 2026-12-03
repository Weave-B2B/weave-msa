package com.weave.common.entity;
import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
@Entity @Table(name="company_member_email_verification") @Getter @NoArgsConstructor
public class CompanyMemberEmailVerification {
 @Id @Column(name="company_member_id") private UUID companyMemberId;
 @MapsId @OneToOne(fetch=FetchType.LAZY, optional=false)
 @JoinColumn(name="company_member_id") private CompanyMember member;
 @Column(name="company_name",nullable=false,length=255) private String companyName;
 @Column(name="applicant_name",nullable=false,length=100) private String applicantName;
 @Column(name="company_email",nullable=false,length=320) private String companyEmail;
 @Column(name="business_registration_number",nullable=false,length=10) private String businessRegistrationNumber;
 @Column(name="code_hash",length=64) private String codeHash;
 @Column(name="code_salt",length=64) private String codeSalt;
 @Column(name="code_expires_at") private OffsetDateTime codeExpiresAt;
 @Column(name="last_sent_at") private OffsetDateTime lastSentAt;
 @Column(name="send_window_started_at") private OffsetDateTime sendWindowStartedAt;
 @Column(name="send_count",nullable=false) private int sendCount;
 @Column(name="attempt_count",nullable=false) private int attemptCount;
 @Column(name="verified_at") private OffsetDateTime verifiedAt;
 public static CompanyMemberEmailVerification create(CompanyMember member) {
  var value=new CompanyMemberEmailVerification(); value.member=member; return value;
 }
 public boolean canSend(OffsetDateTime now) {
  return (lastSentAt==null || !now.isBefore(lastSentAt.plusSeconds(60)))
   && (sendWindowStartedAt==null || !now.isBefore(sendWindowStartedAt.plusHours(1)) || sendCount<5);
 }
 public void issue(String company, String name, String email, String businessNumber,
                   String hash, String salt, OffsetDateTime now) {
  if(sendWindowStartedAt==null || !now.isBefore(sendWindowStartedAt.plusHours(1))) {
   sendWindowStartedAt=now; sendCount=0;
  }
  companyName=company; applicantName=name; companyEmail=email;
  businessRegistrationNumber=businessNumber; codeHash=hash; codeSalt=salt;
  lastSentAt=now; codeExpiresAt=now.plusMinutes(10); sendCount++; attemptCount=0; verifiedAt=null;
 }
 public boolean canConfirm(OffsetDateTime now) {
  return verifiedAt==null && codeHash!=null && codeExpiresAt!=null && now.isBefore(codeExpiresAt) && attemptCount<5;
 }
 public void failAttempt() { attemptCount++; }
 public void confirm(OffsetDateTime now) { verifiedAt=now; codeHash=null; codeSalt=null; codeExpiresAt=null; }
}
