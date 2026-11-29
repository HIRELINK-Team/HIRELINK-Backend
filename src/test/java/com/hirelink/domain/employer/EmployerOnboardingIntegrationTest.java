package com.hirelink.domain.employer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.hirelink.domain.auth.service.TokenService;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.entity.UserAccount;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.employer.service.EmployerOnboardingService;
import com.hirelink.domain.workplace.client.NtsBusinessRegistrationClient;
import com.hirelink.domain.workplace.client.PaddleOcrClient;
import com.hirelink.domain.workplace.dto.BusinessRegistrationOcrResponse;
import com.hirelink.global.exception.BusinessRegistrationLookupException;
import com.hirelink.global.exception.UnreadableBusinessRegistrationException;
import com.hirelink.support.PostgreSQLIntegrationTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.hirelink.temporarydemo.TemporaryEmployerDemoReset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmployerOnboardingIntegrationTest extends PostgreSQLIntegrationTest {
    private static final String PATH = "/api/employers/me/onboarding";
    private static final ObjectMapper JSON = new ObjectMapper();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(new byte[32]));
        registry.add("registration-verification.encryption-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource source;
    @Autowired com.hirelink.domain.auth.service.RegistrationCipher cipher;
    @Autowired UserAccountRepository users;
    @Autowired TokenService tokens;
    @Autowired EmployerOnboardingService service;
    @Autowired com.hirelink.domain.auth.service.SocialAuthService social;
    @MockitoBean PaddleOcrClient paddle;
    @MockitoBean NtsBusinessRegistrationClient nts;
    private final HttpClient client = HttpClient.newHttpClient();
    private Long userId;
    private String token;

    @BeforeEach void prepare() {
        jdbc.execute("truncate table temporary_employer_business_demo, employer_onboarding_attempt, developer_inquiry, user_account, social_auth_session restart identity cascade");
        UserAccount user = new UserAccount("employer@example.com", MemberRole.EMPLOYER);
        user.verifyPhoneNumber("01000000000", Instant.now());
        users.saveAndFlush(user);
        userId = user.getId();
        token = tokens.issueTokens(user).accessToken();
        doReturn(new BusinessRegistrationOcrResponse("123-45-67890", null)).when(paddle).recognize(any(), anyString());
        when(nts.isActiveBusiness(anyString())).thenReturn(true);
    }

    @Test void finalSaveRequiresReceiptAndVerifiedFinalNumberAndPreservesAccount() throws Exception {
        var before = jdbc.queryForMap("select * from user_account where id=?", userId);
        assertThat(body(get(PATH)).path("nextStep").asString()).isEqualTo("BASIC_INFORMATION");
        String attempt = restart();
        assertError(post(PATH, attempt, payload("1234567890")), 409, "BUSINESS_DOCUMENT_REQUIRED");
        assertError(verifyBusiness(attempt, "1234567890"), 409, "BUSINESS_DOCUMENT_REQUIRED");
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForMap("select * from user_account where id=?", userId)).isEqualTo(before);
        assertThat(count("employer_profile")).isZero();
        assertError(post(PATH, attempt, payload("1234567890")), 409, "BUSINESS_VERIFICATION_REQUIRED");
        assertThat(verifyBusiness(attempt, "0123456789").statusCode()).isEqualTo(200);
        assertError(post(PATH, attempt, payload("1234567890")), 409, "BUSINESS_VERIFICATION_REQUIRED");
        var response = post(PATH, attempt, payload("0123456789"));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        verify(nts, times(2)).isActiveBusiness("0123456789");
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(count("employer_profile")).isEqualTo(1);
        assertThat(count("workplace")).isEqualTo(1);
        assertThat(count("employer_onboarding_attempt")).isZero();
        assertThat(jdbc.queryForMap("select name, acquisition_channel, phone_number from user_account where id=?", userId))
                .containsEntry("name", "사업주").containsEntry("acquisition_channel", "SEARCH").containsEntry("phone_number", "01000000000");
        assertThat(jdbc.queryForMap("select workplace_address, workplace_base_address, workplace_address_detail, business_registration_file_key from workplace"))
                .containsEntry("workplace_address", "서울시 테스트로 10 2층")
                .containsEntry("workplace_base_address", "서울시 테스트로 10")
                .containsEntry("workplace_address_detail", "2층").containsEntry("business_registration_file_key", null);
        assertThat(body(get(PATH)).path("nextStep").asString()).isEqualTo("DASHBOARD");
        assertError(post(PATH, attempt, payload("0123456789")), 409, "EMPLOYER_ONBOARDING_COMPLETED");
        assertError(post(PATH + "/restart", null, Map.of()), 409, "EMPLOYER_ONBOARDING_COMPLETED");
    }

    @Test void reentryAndNewLoginCannotReuseOldProofButKeepMemberAndPhone() throws Exception {
        var before = jdbc.queryForMap("select * from user_account where id=?", userId);
        String old = ready();
        String fresh = restart();
        assertThat(fresh).isNotEqualTo(old);
        assertError(post(PATH, old, payload("1234567890")), 409, "EMPLOYER_ONBOARDING_RESTART_REQUIRED");
        assertError(post(PATH, fresh, payload("1234567890")), 409, "BUSINESS_DOCUMENT_REQUIRED");
        String priorLogin = token;
        token = tokens.issueTokens(users.findById(userId).orElseThrow()).accessToken();
        assertError(ocr(fresh), 409, "EMPLOYER_ONBOARDING_RESTART_REQUIRED");
        assertThat(body(get(PATH)).path("nextStep").asString()).isEqualTo("BASIC_INFORMATION");
        String current = restart();
        token = priorLogin;
        assertError(ocr(current), 409, "EMPLOYER_ONBOARDING_RESTART_REQUIRED");
        assertThat(jdbc.queryForMap("select * from user_account where id=?", userId)).isEqualTo(before);
        assertThat(count("employer_profile")).isZero();
    }

    @Test void expiredAttemptNeverDeletesAccountOrPermitsFinalSave() throws Exception {
        String attempt = ready();
        jdbc.update("update employer_onboarding_attempt set expires_at=now()-interval '1 second'");
        assertError(post(PATH, attempt, payload("1234567890")), 409, "EMPLOYER_ONBOARDING_RESTART_REQUIRED");
        service.deleteExpiredAttempts();
        assertThat(count("employer_onboarding_attempt")).isZero();
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(body(get(PATH)).path("status").asString()).isEqualTo("REQUIRED");
    }

    @Test void failedReuploadOrReverificationInvalidatesEarlierProof() throws Exception {
        String attempt = ready();
        when(paddle.recognize(any(), anyString())).thenThrow(new UnreadableBusinessRegistrationException());
        assertError(ocr(attempt), 422, "UNREADABLE_BUSINESS_REGISTRATION");
        assertError(post(PATH, attempt, payload("1234567890")), 409, "BUSINESS_DOCUMENT_REQUIRED");
        doReturn(new BusinessRegistrationOcrResponse("123-45-67890", null)).when(paddle).recognize(any(), anyString());
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(verifyBusiness(attempt, "1234567890").statusCode()).isEqualTo(200);
        when(nts.isActiveBusiness(anyString())).thenThrow(new BusinessRegistrationLookupException());
        assertError(verifyBusiness(attempt, "1234567890"), 502, "BUSINESS_REGISTRATION_LOOKUP_FAILED");
        assertError(post(PATH, attempt, payload("1234567890")), 409, "BUSINESS_VERIFICATION_REQUIRED");
    }

    @Test void finalNtsFailureRollsBackProfileButKeepsExistingMemberAndReceipt() throws Exception {
        String attempt = ready();
        var before = jdbc.queryForMap("select * from user_account where id=?", userId);
        when(nts.isActiveBusiness("1234567890")).thenReturn(false);
        assertThat(post(PATH, attempt, payload("1234567890")).statusCode()).isEqualTo(400);
        assertThat(jdbc.queryForMap("select * from user_account where id=?", userId)).isEqualTo(before);
        assertThat(count("employer_profile")).isZero();
        assertThat(count("workplace")).isZero();
        assertThat(count("employer_onboarding_attempt")).isEqualTo(1);
        when(nts.isActiveBusiness("1234567890")).thenReturn(true);
        assertThat(post(PATH, attempt, payload("1234567890")).statusCode()).isEqualTo(201);
    }

    @Test void concurrentFinalSubmitCreatesOnlyOneWorkplace() throws Exception {
        String attempt = ready();
        var request = jsonRequest(PATH, attempt, payload("1234567890"));
        var one = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var two = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        assertThat(List.of(one.get(20, TimeUnit.SECONDS).statusCode(), two.get(20, TimeUnit.SECONDS).statusCode()))
                .containsExactlyInAnyOrder(201, 409);
        assertThat(count("workplace")).isEqualTo(1);
    }

    @Test void studentsAndUnauthenticatedUsersCannotUseEmployerFlow() throws Exception {
        String attempt = restart();
        assertThat(client.send(HttpRequest.newBuilder(uri(PATH)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        UserAccount student = users.saveAndFlush(new UserAccount("student@example.com", MemberRole.STUDENT));
        token = tokens.issueTokens(student).accessToken();
        assertThat(get(PATH).statusCode()).isEqualTo(403);
        assertThat(post(PATH + "/restart", null, Map.of()).statusCode()).isEqualTo(403);
        assertThat(ocr(attempt).statusCode()).isEqualTo(403);
        assertThat(count("employer_profile")).isZero();
        assertThat(count("user_account")).isEqualTo(2);
    }

    @Test void fullAddressRemainsAvailableAndDetailOnlyEditsKeepCoordinates() throws Exception {
        String attempt = ready();
        long workplace = body(post(PATH, attempt, payload("1234567890"))).path("workplaceId").asLong();
        var detail = body(get("/api/workplaces/" + workplace));
        assertThat(detail.path("workplaceAddress").asString()).isEqualTo("서울시 테스트로 10");
        assertThat(detail.path("workplaceAddressDetail").asString()).isEqualTo("2층");
        var update = client.send(builder("/api/workplaces/" + workplace, null)
                .header("Content-Type", "application/json").method("PATCH", HttpRequest.BodyPublishers.ofString("{\"workplaceAddressDetail\":\"3층\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(update.statusCode()).as(update.body()).isEqualTo(200);
        assertThat(body(update).path("latitude")).isEqualTo(detail.path("latitude"));
        assertThat(jdbc.queryForObject("select workplace_address from workplace where id=?", String.class, workplace)).isEqualTo("서울시 테스트로 10 3층");
    }

    @Test void migrationPreservesExistingAddressesAndMarksOnlyPreviouslyCompleteEmployers() throws Exception {
        jdbc.update("insert into employer_profile(id, position) values (?,?)", userId, "대표");
        var old = post("/api/workplaces", null, payload("1234567890").get("workplace"));
        assertThat(old.statusCode()).as(old.body()).isEqualTo(201);
        jdbc.update("update workplace set workplace_address='기존 전체 주소 502호', workplace_base_address=null, workplace_address_detail=null");
        var before = jdbc.queryForMap("select * from workplace");
        var partial = users.saveAndFlush(new UserAccount("partial@example.com", MemberRole.EMPLOYER));
        jdbc.update("insert into employer_profile(id) values (?)", partial.getId());
        String migration;
        try (var input = getClass().getResourceAsStream("/db/migration/V44__employer_onboarding_and_split_address.sql")) {
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        int start = migration.indexOf("UPDATE employer_profile");
        jdbc.execute(migration.substring(start, migration.indexOf(';', start) + 1));
        assertThat(body(get(PATH)).path("status").asString()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForMap("select * from workplace")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select onboarding_completed_at from employer_profile where id=?", java.sql.Timestamp.class, partial.getId())).isNull();
        var detail = body(get("/api/workplaces/" + body(old).path("workplaceId").asLong()));
        assertThat(detail.path("workplaceAddress").asString()).isEqualTo("기존 전체 주소 502호");
        assertThat(detail.path("workplaceAddressDetail").isNull()).isTrue();
    }

    @Test void openApiDescribesBearerAttemptAndAtomicSave() throws Exception {
        var doc = body(get("/v3/api-docs"));
        var operation = doc.path("paths").path(PATH).path("post");
        assertThat(operation.path("responses").has("201")).isTrue();
        assertThat(operation.path("responses").has("409")).isTrue();
        assertThat(operation.path("description").asString()).contains("한 트랜잭션", "국세청 상태를 다시 조회", "임시 시연 계정");
        assertThat(operation.path("parameters").toString()).contains("X-Onboarding-Attempt");
        assertThat(doc.path("components").path("schemas").path("WorkplaceDetailResponse").path("properties").has("workplaceAddressDetail")).isTrue();
    }

    @Test void demoRequiresUploadAndVerificationThenCompletesWithoutNts() throws Exception {
        demoIdentity();
        when(nts.isActiveBusiness(anyString())).thenThrow(new BusinessRegistrationLookupException());
        doReturn(new BusinessRegistrationOcrResponse("312-45-78124", null)).when(paddle).recognize(any(), anyString());
        String attempt = restart();
        assertError(verifyBusiness(attempt, "3124578124"), 409, "BUSINESS_DOCUMENT_REQUIRED");
        assertError(post(PATH, attempt, payload("3124578124")), 409, "BUSINESS_DOCUMENT_REQUIRED");
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertError(post(PATH, attempt, payload("3124578124")), 409, "BUSINESS_VERIFICATION_REQUIRED");
        assertThat(body(verifyBusiness(attempt, "312-45-78124")).path("valid").asBoolean()).isTrue();
        assertThat(post(PATH, attempt, payload("3124578124")).statusCode()).isEqualTo(201);
        verifyNoInteractions(nts);
        verify(paddle).recognize(any(), anyString());
        assertThat(jdbc.queryForObject("select business_registration_number from workplace", String.class)).isEqualTo("3124578124");
        assertThat(jdbc.queryForObject("select business_registration_file_key from workplace", String.class)).isNull();
        assertThat(body(get(PATH)).path("status").asString()).isEqualTo("COMPLETED");
    }

    @Test void sampleNumberOnOrdinaryAccountStillUsesNts() throws Exception {
        when(nts.isActiveBusiness("3124578124")).thenReturn(false);
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isFalse();
        verify(nts).isActiveBusiness("3124578124");
        assertError(post(PATH, attempt, payload("3124578124")), 409, "BUSINESS_VERIFICATION_REQUIRED");
    }

    @Test void demoOtherNumbersAndLegacyApisKeepNtsChecks() throws Exception {
        demoIdentity();
        when(nts.isActiveBusiness(anyString())).thenReturn(false);
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "1234567890")).path("valid").asBoolean()).isFalse();
        verify(nts).isActiveBusiness("1234567890");
        assertThat(body(post("/api/workplaces/business-registration/verify", null,
                Map.of("businessRegistrationNumber", "3124578124"))).path("valid").asBoolean()).isFalse();
        jdbc.update("insert into employer_profile(id) values (?)", userId);
        assertThat(post("/api/workplaces", null, payload("3124578124").get("workplace")).statusCode()).isEqualTo(400);
        verify(nts, times(2)).isActiveBusiness("3124578124");
        assertThat(count("workplace")).isZero();
    }

    @Test void demoFinalSaveRechecksIdentityInsteadOfTrustingPriorVerification() throws Exception {
        demoIdentity();
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isTrue();
        jdbc.update("delete from temporary_employer_business_demo");
        when(nts.isActiveBusiness("3124578124")).thenReturn(false);
        assertThat(post(PATH, attempt, payload("3124578124")).statusCode()).isEqualTo(400);
        assertThat(count("workplace")).isZero();
        assertThat(count("employer_profile")).isZero();
        verify(nts).isActiveBusiness("3124578124");
    }

    @Test void demoFailedOcrAndExpiredAttemptCannotBeBypassed() throws Exception {
        demoIdentity();
        String attempt = restart();
        when(paddle.recognize(any(), anyString())).thenThrow(new UnreadableBusinessRegistrationException());
        assertError(ocr(attempt), 422, "UNREADABLE_BUSINESS_REGISTRATION");
        assertError(verifyBusiness(attempt, "3124578124"), 409, "BUSINESS_DOCUMENT_REQUIRED");
        jdbc.update("update employer_onboarding_attempt set expires_at=now()-interval '1 second'");
        assertError(verifyBusiness(attempt, "3124578124"), 409, "EMPLOYER_ONBOARDING_RESTART_REQUIRED");
        verifyNoInteractions(nts);
    }

    @Test void matchingLocalEmailAndUnverifiedGoogleEmailDoNotEnableDemo() throws Exception {
        jdbc.update("update user_account set email='re.fit303@gmail.com' where id=?", userId);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'LOCAL','demo-local')", userId);
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "unverified-subject", MemberRole.EMPLOYER, null);
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.KAKAO,
                "kakao-subject", MemberRole.EMPLOYER, "re.fit303@gmail.com");
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "student-subject", MemberRole.STUDENT, "re.fit303@gmail.com");
        assertThat(count("temporary_employer_business_demo")).isZero();
        when(nts.isActiveBusiness("3124578124")).thenReturn(false);
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isFalse();
        verify(nts).isActiveBusiness("3124578124");
    }

    @Test void formerDemoEmailCannotRegisterBypassOrResetEvenWithStaleIdentity() throws Exception {
        jdbc.update("update user_account set email='sunny047069@gmail.com' where id=?", userId);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'GOOGLE','former-demo-subject')", userId);
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "former-demo-subject", MemberRole.EMPLOYER, "sunny047069@gmail.com", "former-refresh");
        assertThat(count("temporary_employer_business_demo")).isZero();

        jdbc.update("insert into temporary_employer_business_demo(provider_user_id,refresh_token) values (?,?)",
                "former-demo-subject", cipher.encrypt("former-refresh", "employer-demo:GOOGLE:former-demo-subject"));
        when(nts.isActiveBusiness("3124578124")).thenReturn(false);
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isFalse();
        verify(nts).isActiveBusiness("3124578124");

        var command = new TemporaryEmployerDemoReset(source, identity -> {
            throw new AssertionError("Former demo account must not be unlinked");
        });
        assertThat(command.run(true)).contains("nothing changed");
        assertThat(jdbc.queryForObject("select count(*) from user_account where id=?", Long.class, userId)).isEqualTo(1);
    }

    @Test void registeredDemoSubjectDoesNotAuthorizeDifferentGoogleIdentity() throws Exception {
        demoIdentity();
        jdbc.update("update auth_account set provider_user_id='other-subject' where user_id=?", userId);
        when(nts.isActiveBusiness("3124578124")).thenReturn(false);
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isFalse();
        verify(nts).isActiveBusiness("3124578124");
    }

    @Test void resetRemovesCompletedEmployerButPreservesOtherMembersAndCanRepeat() throws Exception {
        completeDemo();
        long oldId = userId;
        var other = users.saveAndFlush(new UserAccount("unrelated@example.com", MemberRole.STUDENT));
        var before = jdbc.queryForMap("select * from user_account where id=?", other.getId());
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var command = new TemporaryEmployerDemoReset(source, identity -> {
            assertThat(identity.encryptedRefreshToken()).doesNotContain("employer-refresh");
            assertThat(cipher.decrypt(identity.encryptedRefreshToken(), "employer-demo:GOOGLE:" + identity.subject())).isEqualTo("employer-refresh");
            assertThat(jdbc.queryForObject("select count(*) from user_account where id=?", Long.class, oldId)).isZero();
            calls.incrementAndGet();
        });
        assertThat(command.run(false)).startsWith("CHECK OK");
        assertThat(count("workplace")).isEqualTo(1);
        assertThat(calls.get()).isZero();
        assertThat(command.run(true, true)).startsWith("RESET COMPLETE");
        assertThat(calls.get()).isEqualTo(1);
        assertThat(command.run(true)).contains("nothing changed");
        assertThat(calls.get()).isEqualTo(1);
        for (String table : List.of("employer_profile", "workplace", "employer_onboarding_attempt", "auth_account", "refresh_token", "temporary_employer_business_demo", "social_auth_session")) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(jdbc.queryForMap("select * from user_account where id=?", other.getId())).isEqualTo(before);
        assertThat(get(PATH).statusCode()).isEqualTo(401);
        UserAccount next = new UserAccount("re.fit303@gmail.com", MemberRole.EMPLOYER);
        next.verifyPhoneNumber("01000000000", Instant.now());
        users.saveAndFlush(next);
        userId = next.getId();
        token = tokens.issueTokens(next).accessToken();
        assertThat(userId).isNotEqualTo(oldId);
        completeDemo();
        assertThat(count("workplace")).isEqualTo(1);
        assertThat(body(get(PATH)).path("status").asString()).isEqualTo("COMPLETED");
    }

    @Test void resetBeforeAccountCreationCleansExpiredDraftWithoutDeletingOtherUser() {
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "new-demo-subject", MemberRole.EMPLOYER, "re.fit303@gmail.com", "employer-refresh");
        jdbc.update("update social_auth_session set expires_at=now()-interval '1 second'");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var command = new TemporaryEmployerDemoReset(source, identity -> calls.incrementAndGet());
        assertThat(command.run(false)).contains("signup drafts");
        assertThat(command.run(true)).startsWith("RESET COMPLETE");
        assertThat(count("social_auth_session")).isZero();
        assertThat(count("temporary_employer_business_demo")).isZero();
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(calls.get()).isZero();
    }

    @Test void unlinkFailureRollsBackEmployerWorkplaceAndLoginData() throws Exception {
        completeDemo();
        var member = jdbc.queryForMap("select * from user_account where id=?", userId);
        var workplace = jdbc.queryForMap("select * from workplace");
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new IllegalStateException("mock unlink failed"); });
        assertThatThrownBy(() -> command.run(true, true)).hasMessageContaining("mock unlink failed");
        assertThat(jdbc.queryForMap("select * from user_account where id=?", userId)).isEqualTo(member);
        assertThat(jdbc.queryForMap("select * from workplace")).isEqualTo(workplace);
        assertThat(count("temporary_employer_business_demo")).isEqualTo(1);
        assertThat(count("auth_account")).isEqualTo(1);
        assertThat(count("refresh_token")).isGreaterThan(0);
    }

    @Test void signupResetDoesNotRequireOfflineTokenButExplicitUnlinkDoes() {
        demoIdentity();
        jdbc.update("insert into user_term_agreement(user_id,term_type_id,is_agreed,agreed_at,term_version) select ?,id,true,now(),current_version from term_type where is_social_signup",userId);
        jdbc.update("insert into phone_verification(user_id,phone_number,code_hash,expires_at) values (?,'01000000000','qa-hash',now()+interval '3 minutes')",userId);
        assertThat(count("user_term_agreement")).isGreaterThan(0);
        assertThat(count("phone_verification")).isEqualTo(1);
        String encrypted = jdbc.queryForObject("select refresh_token from temporary_employer_business_demo", String.class);
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "employer-demo-subject", MemberRole.EMPLOYER, "re.fit303@gmail.com");
        assertThat(jdbc.queryForObject("select refresh_token from temporary_employer_business_demo", String.class)).isEqualTo(encrypted);
        jdbc.update("update temporary_employer_business_demo set refresh_token=null");
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Must not unlink"); });
        assertThatThrownBy(() -> command.run(false, true)).hasMessageContaining("unlink permission missing");
        assertThatThrownBy(() -> command.run(true, true)).hasMessageContaining("unlink permission missing");
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(command.run(false)).startsWith("CHECK OK");
        assertThat(command.run(true)).contains("Google connection kept");
        assertThat(count("user_account")).isZero();
        String signup = social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "employer-demo-subject", MemberRole.EMPLOYER, "re.fit303@gmail.com");
        assertThat(social.getResult(signup).response().status().name()).isEqualTo("SIGNUP_REQUIRED");
        assertThat(count("user_term_agreement")).isZero();
        assertThat(count("phone_verification")).isZero();
        assertThat(command.run(true)).startsWith("RESET COMPLETE");
        assertThat(command.run(true)).contains("nothing changed");
    }

    @Test void resetRemovesJobPostingsWithoutUnlink() throws Exception {
        completeDemo();
        long workplace = jdbc.queryForObject("select id from workplace", Long.class);
        jdbc.update("insert into job_posting(workplace_id,status) values (?,'DRAFT')", workplace);
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Must not unlink"); });
        assertThat(command.run(false)).contains("jobs=1");
        assertThat(count("job_posting")).isEqualTo(1);
        assertThat(command.run(true)).startsWith("RESET COMPLETE");
        assertThat(count("job_posting")).isZero();
        assertThat(count("workplace")).isZero();
        assertThat(count("user_account")).isZero();
    }

    @Test void resetRefusesWrongAccountAndAdditionalLinkedAccounts() {
        demoIdentity();
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Must not unlink"); });
        jdbc.update("update user_account set email='other@example.com' where id=?", userId);
        assertThatThrownBy(() -> command.run(true)).hasMessageContaining("Not the demo employer");
        jdbc.update("update user_account set email='re.fit303@gmail.com',role='STUDENT' where id=?", userId);
        assertThatThrownBy(() -> command.run(true)).hasMessageContaining("Not the demo employer");
        jdbc.update("update user_account set role='EMPLOYER' where id=?", userId);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'KAKAO','extra')", userId);
        assertThatThrownBy(() -> command.run(true)).hasMessageContaining("Additional linked account");
        assertThat(count("auth_account")).isEqualTo(2);
    }

    @Test void emailAloneCannotAuthorizeResetWithoutVerifiedDemoIdentity() {
        jdbc.update("update user_account set email='re.fit303@gmail.com' where id=?",userId);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'LOCAL','qa-local')",userId);
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Must not unlink"); });
        assertThatThrownBy(() -> command.run(false)).hasMessageContaining("verified demo identity is missing");
        assertThatThrownBy(() -> command.run(true)).hasMessageContaining("verified demo identity is missing");
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(count("auth_account")).isEqualTo(1);
    }

    @Test void qaResetRemovesOnlyDemoRelationsAndInvalidatesSharedRecommendationBatch() throws Exception {
        completeDemo();
        long demoWorkplace = jdbc.queryForObject("select id from workplace", Long.class);
        long student = users.saveAndFlush(new UserAccount("qa-student@example.com", MemberRole.STUDENT)).getId();
        long otherEmployer = users.saveAndFlush(new UserAccount("preserved-employer@example.com", MemberRole.EMPLOYER)).getId();
        jdbc.update("insert into student_profile(id,birth_date,nationality,current_region,korean_level) values (?,'2000-01-01','VN','서울','BEGINNER')", student);
        long otherWorkplace = jdbc.queryForObject("""
                insert into workplace(employer_user_id,workplace_name,business_registration_number,business_type_id,
                    workplace_address,latitude,longitude,employee_count_range)
                select ?, 'preserved', '0000000046', business_type_id, workplace_address,latitude,longitude,employee_count_range
                from workplace where id=? returning id
                """,Long.class,otherEmployer,demoWorkplace);
        long demoJob = jdbc.queryForObject("insert into job_posting(workplace_id,status) values (?,'RECRUITING') returning id",Long.class,demoWorkplace);
        long otherJob = jdbc.queryForObject("insert into job_posting(workplace_id,status) values (?,'RECRUITING') returning id",Long.class,otherWorkplace);
        jdbc.update("insert into job_posting_work_time(job_posting_id,day_of_week,start_time,end_time) values (?,'MONDAY','09:00','12:00')",demoJob);
        jdbc.update("insert into job_posting_work_time(job_posting_id,day_of_week,start_time,end_time) values (?,'TUESDAY','09:00','12:00')",otherJob);
        long batch = jdbc.queryForObject("insert into recommendation_batch(student_profile_id,algorithm_version,input_snapshot,created_at) values (?,'qa','{}',now()) returning id",Long.class,student);
        long demoApplication = qaApplication(student,batch,demoJob,1);
        long otherApplication = qaApplication(student,batch,otherJob,2);
        long demoOffer = qaOffer(demoApplication);
        long otherOffer = qaOffer(otherApplication);
        jdbc.update("insert into employment_match(employment_offer_id,completed_at) values (?,now()),(?,now())",demoOffer,otherOffer);
        for (long offer : List.of(demoOffer,otherOffer)) {
            jdbc.update("insert into employment_popup_notification(recipient_user_id,notification_type,employment_offer_id,created_at) values (?,'OFFER_CREATED',?,now())",student,offer);
        }
        for (long employer : List.of(userId,otherEmployer)) {
            jdbc.update("insert into developer_inquiry(author_user_id,user_role,reply_email,inquiry_type,title,content,submitted_at) values (?,'EMPLOYER','qa@example.com','QA','QA','QA',now())",employer);
        }
        // Old identities must not block or become targets of the new designated account reset.
        jdbc.update("insert into temporary_employer_business_demo(provider_user_id) values ('stale-former-subject')");
        jdbc.update("update temporary_employer_business_demo set refresh_token=null");
        var preserved = jdbc.queryForMap("select * from user_account where id=?",otherEmployer);
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Default reset must not unlink"); });
        assertThat(command.run(false)).contains("jobs=1", "applications=1", "offers=1", "matches=1", "inquiries=1");
        assertThat(count("application")).isEqualTo(2);

        // An unhandled dependent table must roll back the entire QA cleanup.
        jdbc.execute("create table qa_reset_fk_guard(user_id bigint references user_account(id))");
        try {
            jdbc.update("insert into qa_reset_fk_guard values (?)",userId);
            assertThatThrownBy(() -> command.run(true)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(count("employment_match")).isEqualTo(2);
            assertThat(count("application")).isEqualTo(2);
            assertThat(count("developer_inquiry")).isEqualTo(2);
            assertThat(jdbc.queryForObject("select invalidated_at from recommendation_batch where id=?",java.sql.Timestamp.class,batch)).isNull();
        } finally { jdbc.execute("drop table qa_reset_fk_guard"); }

        assertThat(command.run(true)).startsWith("RESET COMPLETE");
        assertThat(jdbc.queryForMap("select * from user_account where id=?",otherEmployer)).isEqualTo(preserved);
        assertThat(jdbc.queryForObject("select count(*) from student_profile where id=?",Long.class,student)).isEqualTo(1);
        for (String table : List.of("workplace","job_posting","job_posting_work_time","recommendation","application","employment_offer","employment_match","employment_popup_notification","developer_inquiry")) {
            assertThat(count(table)).as(table).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("select id from application",Long.class)).isEqualTo(otherApplication);
        assertThat(jdbc.queryForObject("select id from employment_offer",Long.class)).isEqualTo(otherOffer);
        assertThat(jdbc.queryForObject("select job_posting_id from recommendation",Long.class)).isEqualTo(otherJob);
        assertThat(jdbc.queryForObject("select invalidated_at from recommendation_batch where id=?",java.sql.Timestamp.class,batch)).isNotNull();
        assertThat(jdbc.queryForObject("select provider_user_id from temporary_employer_business_demo",String.class)).isEqualTo("stale-former-subject");
        assertThat(command.run(true)).contains("nothing changed");
        assertThat(get(PATH).statusCode()).isEqualTo(401);
        String signup = social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "employer-demo-subject",MemberRole.EMPLOYER,"re.fit303@gmail.com");
        assertThat(social.getResult(signup).response().status().name()).isEqualTo("SIGNUP_REQUIRED");
        assertThat(count("user_term_agreement")).isZero();
    }

    private long qaApplication(long student,long batch,long job,int rank) {
        long recommendation = jdbc.queryForObject("insert into recommendation(batch_id,job_posting_id,rank,score,created_at) values (?,?,?,80,now()) returning id",Long.class,batch,job,rank);
        return jdbc.queryForObject("""
                insert into application(recommendation_id,student_profile_id,job_posting_id,desired_start_date,
                    snapshot_version,application_snapshot,status,employer_response_deadline,applied_at)
                values (?,?,?,current_date,1,'{}','COMPLETED',now()+interval '24 hours',now()) returning id
                """,Long.class,recommendation,student,job);
    }

    private long qaOffer(long application) {
        return jdbc.queryForObject("insert into employment_offer(application_id,status,student_response_deadline,offered_at) values (?,'ACCEPTED',now()+interval '24 hours',now()) returning id",Long.class,application);
    }

    @Test void resetStopsForStoredFilesAndRollsBackUnexpectedForeignKeys() throws Exception {
        completeDemo();
        var command = new TemporaryEmployerDemoReset(source, identity -> { throw new AssertionError("Must not unlink"); });
        jdbc.update("update workplace set business_registration_file_key='stored-file'");
        assertThatThrownBy(() -> command.run(true)).hasMessageContaining("Stored business files");
        jdbc.update("update workplace set business_registration_file_key=null");
        jdbc.execute("create table demo_reset_fk_guard(user_id bigint references user_account(id))");
        try {
            jdbc.update("insert into demo_reset_fk_guard values (?)", userId);
            assertThatThrownBy(() -> command.run(true)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            assertThat(count("workplace")).isEqualTo(1);
            assertThat(count("auth_account")).isEqualTo(1);
            assertThat(count("temporary_employer_business_demo")).isEqualTo(1);
        } finally { jdbc.execute("drop table demo_reset_fk_guard"); }
    }

    private void completeDemo() throws Exception {
        demoIdentity();
        String attempt = restart();
        assertThat(ocr(attempt).statusCode()).isEqualTo(200);
        assertThat(body(verifyBusiness(attempt, "3124578124")).path("valid").asBoolean()).isTrue();
        var response = post(PATH, attempt, payload("3124578124"));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private void demoIdentity() {
        jdbc.update("update user_account set email='re.fit303@gmail.com' where id=?", userId);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'GOOGLE','employer-demo-subject')", userId);
        social.createSession(com.hirelink.domain.auth.entity.AuthProvider.GOOGLE,
                "employer-demo-subject", MemberRole.EMPLOYER, "re.fit303@gmail.com", "employer-refresh");
        assertThat(count("temporary_employer_business_demo")).isEqualTo(1);
    }

    private String ready() throws Exception {
        String attempt = restart();
        var ocr = ocr(attempt); assertThat(ocr.statusCode()).as(ocr.body()).isEqualTo(200);
        assertThat(body(ocr).propertyNames()).containsExactly("businessRegistrationNumber");
        var verified = verifyBusiness(attempt, "1234567890"); assertThat(verified.statusCode()).as(verified.body()).isEqualTo(200);
        return attempt;
    }
    private String restart() throws Exception {
        var response = post(PATH + "/restart", null, Map.of());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return body(response).path("attemptId").asString();
    }
    private Map<String,Object> payload(String number) {
        return Map.of("profile", Map.of("name", "사업주", "acquisitionChannel", "SEARCH"), "workplace",
                Map.of("workplaceName", "테스트 사업장", "businessRegistrationNumber", number, "businessTypeId", 1,
                        "employeeCountRange", "UNDER_5", "workplaceAddress", "서울시 테스트로 10", "workplaceAddressDetail", "2층",
                        "latitude", 37.5, "longitude", 127.0));
    }
    private HttpResponse<String> verifyBusiness(String attempt, String number) throws Exception {
        return post(PATH + "/business-registration/verify", attempt, Map.of("businessRegistrationNumber", number));
    }
    private HttpResponse<String> ocr(String attempt) throws Exception {
        String boundary = "employer-boundary";
        byte[] prefix = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"businessRegistrationFile\"; filename=\"test.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] magic = new byte[]{(byte)137,80,78,71,13,10,26,10};
        byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[prefix.length + magic.length + suffix.length];
        System.arraycopy(prefix,0,bytes,0,prefix.length); System.arraycopy(magic,0,bytes,prefix.length,magic.length);
        System.arraycopy(suffix,0,bytes,prefix.length+magic.length,suffix.length);
        return client.send(builder(PATH + "/business-registration/ocr", attempt).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpRequest.Builder builder(String path, String attempt) {
        var builder = HttpRequest.newBuilder(uri(path)).header("Authorization", "Bearer " + token);
        if (attempt != null) builder.header("X-Onboarding-Attempt", attempt);
        return builder;
    }
    private HttpRequest jsonRequest(String path, String attempt, Object value) {
        return builder(path, attempt).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(value))).build();
    }
    private HttpResponse<String> post(String path, String attempt, Object value) throws Exception {
        return client.send(jsonRequest(path, attempt, value), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> get(String path) throws Exception {
        return client.send(builder(path, null).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    private URI uri(String path) { return URI.create("http://localhost:" + port + path); }
    private JsonNode body(HttpResponse<String> response) { return JSON.readTree(response.body()); }
    private long count(String table) { return jdbc.queryForObject("select count(*) from " + table, Long.class); }
    private void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(body(response).path("code").asString()).isEqualTo(code);
    }
}
