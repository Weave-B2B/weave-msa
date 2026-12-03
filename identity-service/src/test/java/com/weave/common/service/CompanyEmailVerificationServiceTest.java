package com.weave.common.service;
import com.weave.common.dto.CompanyEmailVerificationDtos;
import com.weave.common.entity.*;
import com.weave.common.repository.*;
import com.weave.common.exception.CompanyVerificationErrorCode;
import com.weave.global.auth.*;
import com.weave.global.exception.BusinessException;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class CompanyEmailVerificationServiceTest {
 CompanyMemberRepository members=mock(CompanyMemberRepository.class);
 CompanyMemberEmailVerificationRepository verifications=mock(CompanyMemberEmailVerificationRepository.class);
 AuthMailService mail=mock(AuthMailService.class);
 UUID id=UUID.randomUUID(),companyId=UUID.randomUUID(),userId=UUID.randomUUID();
 CurrentMember actor=new CurrentMember(userId,companyId,id,CompanyRole.PM);
 CompanyMember member=mock(CompanyMember.class);
 CompanyEmailVerificationService service;
 CompanyMemberEmailVerification saved;
 Clock clock=Clock.fixed(Instant.parse("2026-12-01T01:00:00Z"),ZoneOffset.UTC);
 @BeforeEach void setup() {
  var company=mock(Company.class);var user=mock(AppUser.class);
  when(company.getCompanyId()).thenReturn(companyId);when(company.getCompanyName()).thenReturn("Weave");
  when(user.getUserId()).thenReturn(userId);when(member.getCompany()).thenReturn(company);
  when(member.getUser()).thenReturn(user);when(member.getMemberStatus()).thenReturn("ACTIVE");
  when(member.getCompanyMemberId()).thenReturn(id);
  when(members.findById(id)).thenReturn(Optional.of(member));when(members.findByCompanyMemberId(id)).thenReturn(Optional.of(member));
  when(verifications.findById(id)).thenAnswer(i->Optional.ofNullable(saved));
  when(verifications.save(any())).thenAnswer(i->{saved=i.getArgument(0);return saved;});
  service=new CompanyEmailVerificationService(members,verifications,mail,clock);
 }
 CompanyEmailVerificationDtos.Request request(){return new CompanyEmailVerificationDtos.Request("Weave","Tester","test@example.invalid","1234567890");}
 String issue(){
  service.request(actor,request());var code=org.mockito.ArgumentCaptor.forClass(String.class);
  verify(mail).sendCompanyVerificationCode(eq("test@example.invalid"),eq("Tester"),code.capture(),eq(10L));return code.getValue();
 }
 @Test void missingVerificationOnlyReportsStatus(){assertFalse(service.status(actor).verified());verify(member,never()).updateMembership(any(),any(),any());}
 @Test void correctCodeVerifiesWithoutChangingRole(){String code=issue();assertTrue(service.confirm(actor,code).verified());verify(member,never()).updateMembership(any(),any(),any());}
 @Test void wrongCodeIsCountedAndCannotVerify(){issue();assertThrows(BusinessException.class,()->service.confirm(actor,"abcdef"));assertEquals(1,saved.getAttemptCount());assertNull(saved.getVerifiedAt());}
 @Test void fifthWrongCodeLocksEvenCorrectCode(){String code=issue();for(int i=0;i<5;i++)assertThrows(BusinessException.class,()->service.confirm(actor,"abcdef"));var ex=assertThrows(BusinessException.class,()->service.confirm(actor,code));assertEquals(CompanyVerificationErrorCode.COMPANY_EMAIL_CODE_EXPIRED,ex.getErrorCode());}
 @Test void confirmedCodeCannotBeReplayed(){String code=issue();service.confirm(actor,code);assertThrows(BusinessException.class,()->service.confirm(actor,code));}
 @Test void immediateResendIsLimited(){issue();assertThrows(BusinessException.class,()->service.request(actor,request()));verify(mail,times(1)).sendCompanyVerificationCode(any(),any(),any(),anyLong());}
 @Test void otherCompanyCannotUseVerification(){assertThrows(BusinessException.class,()->service.status(new CurrentMember(userId,UUID.randomUUID(),id,CompanyRole.PM)));}
 @Test void otherUserCannotUseVerification(){assertThrows(BusinessException.class,()->service.status(new CurrentMember(UUID.randomUUID(),companyId,id,CompanyRole.PM)));}
 @Test void expiredCodeCannotVerify(){String code=issue();service=new CompanyEmailVerificationService(members,verifications,mail,Clock.offset(clock,Duration.ofMinutes(10)));assertThrows(BusinessException.class,()->service.confirm(actor,code));}
}
