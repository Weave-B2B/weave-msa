package com.weave.common.integration;

import com.weave.common.entity.*;
import com.weave.common.repository.*;
import com.weave.common.security.GoogleIdTokenVerifierService;
import com.weave.common.security.VerifiedGoogleIdentity;
import com.weave.common.service.AuthSessionService;
import com.weave.identity.IdentityServiceApplication;
import java.util.*;
import java.util.concurrent.*;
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

/** 실제 PostgreSQL·HTTP·JWT·트랜잭션을 검증한다. Google 검증 경계만 테스트 identity로 대체한다. */
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
@SpringBootTest(classes = IdentityServiceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.port=0", "management.server.port=0", "spring.jpa.show-sql=false",
                "app.security.google.client-id=integration-test", "logging.level.root=WARN",
                
                "app.security.jwt.rsa.private-key=", "app.security.jwt.rsa.key-id=", "app.security.jwt.rsa.previous-public-keys="})
class GoogleAccountLinkIntegrationTest {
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
    @Autowired PasswordEncoder passwords;
    @Autowired AuthSessionService sessions;
    @MockitoBean GoogleIdTokenVerifierService google;
    static final String PASSWORD = "OriginalPassword-2026!";
    static final String LINK = "/api/v1/auth/google/link";

    AppUser user() {
        return users.saveAndFlush(AppUser.newPasswordUser("Original name", UUID.randomUUID() + "@example.invalid", passwords.encode(PASSWORD)));
    }
    String token(AppUser user) { return sessions.startSession(user.getUserId(), user.getEmail()).accessToken(); }
    ResponseEntity<Map> post(String path, Object body, String token) {
        HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        return http.postForEntity(path, new HttpEntity<>(body, headers), Map.class);
    }
    ResponseEntity<Map> get(String path, String token) {
        HttpHeaders headers = new HttpHeaders(); if (token != null) headers.setBearerAuth(token);
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
    }
    Map<String, String> linkBody(String idToken) { return Map.of("idToken", idToken, "currentPassword", PASSWORD); }
    void identity(String idToken, String subject, AppUser user) {
        when(google.verify(idToken)).thenReturn(new VerifiedGoogleIdentity(subject, user.getEmail(), "Google name"));
    }

    @Test void linkingPreservesBothLoginsAndMemberships() {
        AppUser user = user(); String jwt = token(user); String subject = UUID.randomUUID().toString(); identity("valid", subject, user);
        Company company = companies.saveAndFlush(Company.create("Google link test", "integration"));
        CompanyMember member = members.saveAndFlush(CompanyMember.newOwner(company, user, user.getUserName(), user.getEmail()));
        ProjectMember project = projects.saveAndFlush(ProjectMember.create(UUID.randomUUID(), member, "VIEWER"));
        var before = post("/api/v1/auth/login", Map.of("email", user.getEmail(), "password", PASSWORD), null);
        var blocked = post("/api/v1/auth/google", Map.of("idToken", "valid"), null);
        assertEquals(409, blocked.getStatusCode().value());
        assertEquals("COMMON_AUTH_ACCOUNT_LINK_REQUIRED", blocked.getBody().get("code"));
        assertTrue(blocked.getBody().get("message").toString().contains("개인 설정"));
        assertEquals(204, post(LINK, linkBody("valid"), jwt).getStatusCode().value());
        assertEquals(204, post(LINK, linkBody("valid"), jwt).getStatusCode().value());
        var state = get(LINK, jwt); assertEquals(true, state.getBody().get("linked")); assertEquals(true, state.getBody().get("passwordLoginAvailable"));
        for (var login : List.of(post("/api/v1/auth/google", Map.of("idToken", "valid"), null), post("/api/v1/auth/login", Map.of("email", user.getEmail(), "password", PASSWORD), null))) {
            assertEquals(200, login.getStatusCode().value());
            assertEquals(user.getUserId().toString(), ((Map) login.getBody().get("user")).get("userId"));
            assertEquals(before.getBody().get("companies"), login.getBody().get("companies"));
        }
        AppUser saved = users.findById(user.getUserId()).orElseThrow();
        assertEquals(user.getEmail(), saved.getEmail()); assertEquals("Original name", saved.getUserName());
        assertEquals(user.getPasswordHash(), saved.getPasswordHash());
        assertEquals("VIEWER", projects.findById(project.getProjectMemberId()).orElseThrow().getProjectRole());
        assertEquals("ACTIVE", members.findById(member.getCompanyMemberId()).orElseThrow().getMemberStatus());
    }

    @Test void anonymousAndInvalidInputsCannotLink() {
        assertEquals(401, get(LINK, null).getStatusCode().value());
        assertEquals(401, post(LINK, linkBody("valid"), null).getStatusCode().value());
        AppUser user = user(); String jwt = token(user); identity("valid", "valid-sub", user);
        assertEquals(400, post(LINK, Map.of("idToken", "valid", "currentPassword", ""), jwt).getStatusCode().value());
        var wrong = post(LINK, Map.of("idToken", "valid", "currentPassword", "wrong"), jwt);
        assertEquals(400, wrong.getStatusCode().value()); assertEquals("COMMON_PASSWORD_CURRENT_INVALID", wrong.getBody().get("code"));
        when(google.verify("different")).thenReturn(new VerifiedGoogleIdentity("different-sub", "other@example.invalid", "Google"));
        var other = post(LINK, linkBody("different"), jwt); assertEquals(400, other.getStatusCode().value()); assertEquals("COMMON_AUTH_GOOGLE_EMAIL_MISMATCH", other.getBody().get("code"));
        assertTrue(users.findById(user.getUserId()).orElseThrow().getAuthSubject().startsWith("password:"));
    }

    @Test void existingGoogleSubjectCannotBeStolen() {
        AppUser user = user(); String subject = UUID.randomUUID().toString();
        users.saveAndFlush(AppUser.newGoogleUser("google:" + subject, "Other", UUID.randomUUID() + "@example.invalid"));
        identity("owned", subject, user);
        var result = post(LINK, linkBody("owned"), token(user));
        assertEquals(409, result.getStatusCode().value()); assertEquals("COMMON_AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED", result.getBody().get("code"));
        assertTrue(users.findById(user.getUserId()).orElseThrow().getAuthSubject().startsWith("password:"));
    }

    @Test void simultaneousSameSubjectCanOnlyBelongToOneUser() throws Exception {
        AppUser a = user(), b = user(); String ta = token(a), tb = token(b); String subject = UUID.randomUUID().toString();
        CountDownLatch ready = new CountDownLatch(2);
        when(google.verify("race-a")).thenAnswer(call -> { ready.countDown(); assertTrue(ready.await(5, TimeUnit.SECONDS)); return new VerifiedGoogleIdentity(subject, a.getEmail(), null); });
        when(google.verify("race-b")).thenAnswer(call -> { ready.countDown(); assertTrue(ready.await(5, TimeUnit.SECONDS)); return new VerifiedGoogleIdentity(subject, b.getEmail(), null); });
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            var fa = executor.submit(() -> post(LINK, linkBody("race-a"), ta));
            var fb = executor.submit(() -> post(LINK, linkBody("race-b"), tb));
            var results = List.of(fa.get(15, TimeUnit.SECONDS), fb.get(15, TimeUnit.SECONDS));
            assertEquals(List.of(204, 409), results.stream().map(r -> r.getStatusCode().value()).sorted().toList());
            var owner = users.findByAuthSubject("google:" + subject).orElseThrow();
            UUID loser = owner.getUserId().equals(a.getUserId()) ? b.getUserId() : a.getUserId();
            assertTrue(users.findById(loser).orElseThrow().getAuthSubject().startsWith("password:"));
        }
    }

    @Test void linkedPasswordChangeStillWorksAndKeepsGoogleLogin() {
        AppUser user = user(); String jwt = token(user); identity("password-change", UUID.randomUUID().toString(), user);
        assertEquals(204, post(LINK, linkBody("password-change"), jwt).getStatusCode().value());
        assertEquals(true, get("/api/v1/users/me/password", jwt).getBody().get("passwordChangeAllowed"));
        String next = "ChangedPassword-2026!";
        assertEquals(204, post("/api/v1/users/me/password", Map.of("currentPassword", PASSWORD, "newPassword", next, "newPasswordConfirmation", next), jwt).getStatusCode().value());
        assertEquals(401, get(LINK, jwt).getStatusCode().value());
        assertEquals(200, post("/api/v1/auth/login", Map.of("email", user.getEmail(), "password", next), null).getStatusCode().value());
        assertEquals(200, post("/api/v1/auth/google", Map.of("idToken", "password-change"), null).getStatusCode().value());
    }
}
