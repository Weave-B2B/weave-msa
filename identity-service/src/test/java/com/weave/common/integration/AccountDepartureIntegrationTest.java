package com.weave.common.integration;

import com.weave.common.entity.*;
import com.weave.common.repository.*;
import com.weave.common.security.*;
import com.weave.common.service.*;
import com.weave.identity.IdentityServiceApplication;
import java.util.*;
import java.util.concurrent.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="WEAVE_DB_TEST", matches="true")
@SpringBootTest(classes=IdentityServiceApplication.class, webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties={"server.port=0","management.server.port=0","spring.jpa.show-sql=false","logging.level.root=WARN",
 "app.security.google.client-id=integration-test",
 "app.security.jwt.rsa.private-key=","app.security.jwt.rsa.key-id=","app.security.jwt.rsa.previous-public-keys="})
class AccountDepartureIntegrationTest {
    private static final String TEST_SIGNING_KEY = newTestSigningKey();
    private static String newTestSigningKey() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return java.util.Base64.getEncoder().encodeToString(bytes);
    }
    @org.springframework.test.context.DynamicPropertySource
    static void testSigningKey(org.springframework.test.context.DynamicPropertyRegistry properties) {
        properties.add("app.security.jwt.secret-base64", () -> TEST_SIGNING_KEY);
    }

 @Autowired TestRestTemplate http;
 @Autowired AppUserRepository users;
 @Autowired CompanyRepository companies;
 @Autowired CompanyMemberRepository members;
 @Autowired ProjectMemberRepository projects;
 @Autowired AuthSessionRepository sessionRows;
 @Autowired PasswordResetTokenRepository resets;
 @Autowired EmailVerificationRepository verifications;
 @Autowired AuthSessionService sessions;
 @Autowired com.weave.common.facade.CommonFacade facade;
 @Autowired PasswordEncoder passwords;
 @MockitoBean GoogleIdTokenVerifierService google;
 static final String PASSWORD="DeparturePassword-2026!";
 AppUser user(){return users.saveAndFlush(AppUser.newPasswordUser("Synthetic",UUID.randomUUID()+"@example.invalid",passwords.encode(PASSWORD)));}
 String token(AppUser u){return sessions.startSession(u.getUserId(),u.getEmail()).accessToken();}
 Company company(){return companies.saveAndFlush(Company.create("Departure "+UUID.randomUUID(),"test"));}
 CompanyMember member(Company c,AppUser u,boolean owner){var m=CompanyMember.newOwner(c,u,"Synthetic",u.getEmail());if(!owner)m.updateMembership("MEMBER",false,null);return members.saveAndFlush(m);}
 Map<String,String> proof(String action){return Map.of("currentPassword",PASSWORD,"confirmation",action);}
 String companyPath(Company c,String action){return "/api/v1/companies/"+c.getCompanyId()+"/"+action;}
 ResponseEntity<Map> post(String path,Object body,String jwt){var h=new HttpHeaders();h.setContentType(MediaType.APPLICATION_JSON);if(jwt!=null)h.setBearerAuth(jwt);return http.postForEntity(path,new HttpEntity<>(body,h),Map.class);}
 ResponseEntity<Map> get(String path,String jwt){var h=new HttpHeaders();if(jwt!=null)h.setBearerAuth(jwt);return http.exchange(path,HttpMethod.GET,new HttpEntity<>(h),Map.class);}
 @Test void leaveKeepsAccountOtherCompaniesAndSession(){
  var u=user();var a=company();var b=company();member(a,user(),true);var ma=member(a,u,false);var mb=member(b,u,true);
  var pa=projects.saveAndFlush(ProjectMember.create(UUID.randomUUID(),ma,"VIEWER"));var pb=projects.saveAndFlush(ProjectMember.create(UUID.randomUUID(),mb,"PM"));String jwt=token(u);
  assertEquals(204,post(companyPath(a,"leave"),proof("LEAVE_COMPANY"),jwt).getStatusCode().value());
  assertEquals("LEFT",members.findById(ma.getCompanyMemberId()).orElseThrow().getMemberStatus());
  assertNotNull(projects.findById(pa.getProjectMemberId()).orElseThrow().getRemovedAt());
  assertNull(projects.findById(pb.getProjectMemberId()).orElseThrow().getRemovedAt());
  assertEquals("ACTIVE",members.findById(mb.getCompanyMemberId()).orElseThrow().getMemberStatus());
  assertEquals(200,get("/api/v1/users/me",jwt).getStatusCode().value());
  assertFalse(users.findById(u.getUserId()).orElseThrow().isWithdrawn());
  assertThrows(com.weave.global.exception.BusinessException.class,()->facade.getProjectIdsOf(ma.getCompanyMemberId()));
 }
 @Test void lastOwnerCannotLeaveOrPartiallyWithdraw(){
  var u=user();var a=company();var b=company();var ma=member(a,u,true);member(b,user(),true);var mb=member(b,u,false);String jwt=token(u);
  assertEquals(409,post(companyPath(a,"leave"),proof("LEAVE_COMPANY"),jwt).getStatusCode().value());
  var result=post("/api/v1/users/me/withdraw",proof("WITHDRAW_ACCOUNT"),jwt);
  assertEquals(409,result.getStatusCode().value());assertEquals("COMMON_COMPANY_LAST_OWNER",result.getBody().get("code"));
  for(var m:List.of(ma,mb))assertEquals("ACTIVE",members.findById(m.getCompanyMemberId()).orElseThrow().getMemberStatus());
  assertEquals(200,get("/api/v1/users/me",jwt).getStatusCode().value());
 }
 @Test void ownerTransferThenLeaveAndInvalidTargets(){
  var u=user();var c=company();var owner=member(c,u,true);var target=member(c,user(),false);String jwt=token(u);
  for(UUID id:List.of(owner.getCompanyMemberId(),UUID.randomUUID()))assertEquals(400,post(companyPath(c,"ownership-transfer"),Map.of("targetCompanyMemberId",id,"proof",proof("TRANSFER_OWNERSHIP")),jwt).getStatusCode().value());
  assertEquals(204,post(companyPath(c,"ownership-transfer"),Map.of("targetCompanyMemberId",target.getCompanyMemberId(),"proof",proof("TRANSFER_OWNERSHIP")),jwt).getStatusCode().value());
  assertEquals("OWNER",members.findById(target.getCompanyMemberId()).orElseThrow().getMemberRole());
  assertEquals("ADMIN",members.findById(owner.getCompanyMemberId()).orElseThrow().getMemberRole());
  assertEquals(204,post(companyPath(c,"leave"),proof("LEAVE_COMPANY"),jwt).getStatusCode().value());
 }
 @Test void simultaneousOwnersCannotBothLeave()throws Exception{
  var c=company();var a=user();var b=user();member(c,a,true);member(c,b,true);String ta=token(a),tb=token(b);var gate=new CountDownLatch(1);
  try(var pool=Executors.newFixedThreadPool(2)){
   var fa=pool.submit(()->{gate.await();return post(companyPath(c,"leave"),proof("LEAVE_COMPANY"),ta).getStatusCode().value();});
   var fb=pool.submit(()->{gate.await();return post(companyPath(c,"leave"),proof("LEAVE_COMPANY"),tb).getStatusCode().value();});gate.countDown();
   assertEquals(List.of(204,409),java.util.stream.Stream.of(fa.get(15,TimeUnit.SECONDS),fb.get(15,TimeUnit.SECONDS)).sorted().toList());
  }
  assertEquals(1,members.findAllByCompany_CompanyId(c.getCompanyId()).stream().filter(m->"ACTIVE".equals(m.getMemberStatus())&&"OWNER".equals(m.getMemberRole())).count());
 }
 @Test void withdrawalRevokesAllSessionsAndTokensAndAllowsFreshRegistration()throws Exception{
  var u=user();String email=u.getEmail();var c=company();member(c,user(),true);var m=member(c,u,false);var project=projects.saveAndFlush(ProjectMember.create(UUID.randomUUID(),m,"VIEWER"));
  String first=token(u),second=token(u);var now=OffsetDateTime.now();
  var reset=resets.saveAndFlush(PasswordResetToken.issue(u.getUserId(),UUID.randomUUID().toString().replace("-","").repeat(2),now,now.plusHours(1)));
  var ev=EmailVerification.issue(email,"b".repeat(64),now,now.plusMinutes(10));ev.markVerified(UUID.randomUUID().toString().replace("-","").repeat(2),now,now.plusMinutes(10));ev=verifications.saveAndFlush(ev);
  var result=post("/api/v1/users/me/withdraw",proof("WITHDRAW_ACCOUNT"),first);assertEquals(204,result.getStatusCode().value());assertTrue(result.getHeaders().getFirst("Set-Cookie").contains("Max-Age=0"));
  var saved=users.findById(u.getUserId()).orElseThrow();assertTrue(saved.isWithdrawn());assertNull(saved.getEmail());assertNull(saved.getPasswordHash());
  assertEquals("탈퇴한 사용자",members.findById(m.getCompanyMemberId()).orElseThrow().getMemberName());assertNotNull(projects.findById(project.getProjectMemberId()).orElseThrow().getRemovedAt());
  assertNotNull(resets.findById(reset.getPasswordResetTokenId()).orElseThrow().getUsedAt());assertNotNull(verifications.findById(ev.getEmailVerificationId()).orElseThrow().getConsumedAt());
  assertTrue(sessionRows.findAllByUserId(u.getUserId()).stream().allMatch(s->s.getRevokedAt()!=null&&s.getUserEmail()==null));
  assertEquals(401,get("/api/v1/users/me",first).getStatusCode().value());assertEquals(401,get("/api/v1/users/me",second).getStatusCode().value());
  assertEquals(401,post("/api/v1/auth/login",Map.of("email",email,"password",PASSWORD),null).getStatusCode().value());
  String raw=UUID.randomUUID().toString();String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
  var fresh=EmailVerification.issue(email,"d".repeat(64),now,now.plusMinutes(10));fresh.markVerified(hash,now,now.plusMinutes(10));verifications.saveAndFlush(fresh);
  var registered=post("/api/v1/auth/register",Map.of("name","New account","email",email,"password",PASSWORD,"verificationToken",raw),null);
  assertEquals(201,registered.getStatusCode().value());assertNotEquals(u.getUserId().toString(),((Map)registered.getBody().get("user")).get("userId"));assertEquals(List.of(),registered.getBody().get("companies"));
  assertTrue(users.existsById(u.getUserId()));assertTrue(companies.existsById(c.getCompanyId()));
  String newJwt=registered.getBody().get("accessToken").toString();
  var invitation=members.saveAndFlush(CompanyMember.newInvitation(c,"Reinvited",email,"MEMBER",false,null));
  var accepted=post("/api/v1/users/me/invitations/"+invitation.getCompanyMemberId()+"/accept",Map.of(),newJwt);
  assertEquals(200,accepted.getStatusCode().value());assertNotEquals(m.getCompanyMemberId().toString(),accepted.getBody().get("companyMemberId"));
  assertEquals("LEFT",members.findById(m.getCompanyMemberId()).orElseThrow().getMemberStatus());
  assertEquals(List.of(),facade.getProjectIdsOf(invitation.getCompanyMemberId()).stream().toList());
 }
 @Test void authenticationAndExplicitConfirmationRequired(){
  var u=user();String jwt=token(u);assertEquals(401,post("/api/v1/users/me/withdraw",proof("WITHDRAW_ACCOUNT"),null).getStatusCode().value());
  assertEquals(400,post("/api/v1/users/me/withdraw",proof("LEAVE_COMPANY"),jwt).getStatusCode().value());
  assertEquals(400,post("/api/v1/users/me/withdraw",Map.of("confirmation","WITHDRAW_ACCOUNT","currentPassword","wrong"),jwt).getStatusCode().value());
  assertFalse(users.findById(u.getUserId()).orElseThrow().isWithdrawn());
 }
 @Test void googleOnlyRequiresSameSubjectNotMerelySameEmail(){
  String sub=UUID.randomUUID().toString();String email=UUID.randomUUID()+"@example.invalid";var u=users.saveAndFlush(AppUser.newGoogleUser("google:"+sub,"Google",email));String jwt=token(u);
  when(google.verify("wrong-sub")).thenReturn(new VerifiedGoogleIdentity("different",email,"Google"));
  assertEquals(403,post("/api/v1/users/me/withdraw",Map.of("confirmation","WITHDRAW_ACCOUNT","idToken","wrong-sub"),jwt).getStatusCode().value());
  when(google.verify("right-sub")).thenReturn(new VerifiedGoogleIdentity(sub,email,"Google"));
  assertEquals(204,post("/api/v1/users/me/withdraw",Map.of("confirmation","WITHDRAW_ACCOUNT","idToken","right-sub"),jwt).getStatusCode().value());
  var fresh=post("/api/v1/auth/google",Map.of("idToken","right-sub"),null);assertEquals(200,fresh.getStatusCode().value());assertNotEquals(u.getUserId().toString(),((Map)fresh.getBody().get("user")).get("userId"));assertEquals(List.of(),fresh.getBody().get("companies"));
 }
 @Test void ownershipOptionsAndForeignCompanyAreCheckedByServer(){
  var u=user();var c=company();member(c,u,true);String jwt=token(u);
  var options=get("/api/v1/users/me/departure-options",jwt);assertEquals(200,options.getStatusCode().value());assertEquals(false,options.getBody().get("canWithdraw"));
  var foreign=company();member(foreign,user(),true);
  assertEquals(403,post(companyPath(foreign,"leave"),proof("LEAVE_COMPANY"),jwt).getStatusCode().value());
  assertFalse(users.findById(u.getUserId()).orElseThrow().isWithdrawn());
 }
 @Test void oldLeftMembershipCannotBeReactivatedThroughManagementApi(){
  var owner=user();var u=user();var c=company();member(c,owner,true);var m=member(c,u,false);
  assertEquals(204,post(companyPath(c,"leave"),proof("LEAVE_COMPANY"),token(u)).getStatusCode().value());
  var h=new HttpHeaders();h.setBearerAuth(token(owner));h.setContentType(MediaType.APPLICATION_JSON);
  var result=http.exchange("/api/v1/companies/"+c.getCompanyId()+"/members/"+m.getCompanyMemberId(),HttpMethod.PATCH,new HttpEntity<>(Map.of("memberStatus","ACTIVE"),h),Map.class);
  assertEquals(409,result.getStatusCode().value());assertEquals("LEFT",members.findById(m.getCompanyMemberId()).orElseThrow().getMemberStatus());
 }

}
