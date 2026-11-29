package com.hirelink.domain.member;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.auth.service.ProviderTokenProtector;
import com.hirelink.domain.auth.service.ProviderUnlinkClient;
import com.hirelink.domain.auth.service.SocialAuthService;
import com.hirelink.domain.auth.service.TokenService;
import com.hirelink.domain.member.dto.EmployerWithdrawalRequest;
import com.hirelink.domain.member.dto.EmployerWithdrawalRequest.Reason;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.entity.UserAccount;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.member.service.EmployerWithdrawalFinalizer;
import com.hirelink.domain.member.service.EmployerWithdrawalProcessor;
import com.hirelink.domain.member.service.EmployerWithdrawalScheduler;
import com.hirelink.domain.member.service.EmployerWithdrawalService;
import com.hirelink.domain.student.service.EmployerStudentDocumentService;
import com.hirelink.global.exception.SocialAuthException;
import com.hirelink.global.exception.WithdrawnAccountException;
import com.hirelink.support.PostgreSQLIntegrationTest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "jwt.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY3ODkwMTI=",
    "auth.withdrawal.enabled=true", "auth.withdrawal.employer-enabled=true",
    "auth.withdrawal.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "auth.withdrawal.cleanup-initial-delay=3600000", "student-working-conditions.refresh-enabled=false"})
class EmployerWithdrawalIntegrationTest extends PostgreSQLIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired EmployerWithdrawalService service;
    @Autowired EmployerWithdrawalProcessor processor;
    @Autowired EmployerWithdrawalFinalizer finalizer;
    @Autowired EmployerWithdrawalScheduler scheduler;
    @Autowired EmployerStudentDocumentService documents;
    @Autowired SocialAuthService social;
    @Autowired TokenService tokens;
    @Autowired ProviderTokenProtector protector;
    @Autowired JwtDecoder jwtDecoder;
    @MockitoBean ProviderUnlinkClient unlink;
    @MockitoBean Clock clock;
    @LocalServerPort int port;
    long employer;
    long workplace;

    @BeforeEach void setup() {
        jdbc.execute("truncate user_account,social_auth_session,temporary_employer_business_demo,employer_onboarding_attempt restart identity cascade");
        reset(unlink);
        at(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        employer=jdbc.queryForObject("""
            insert into user_account(role,email,name,phone_number,phone_verified_at,acquisition_channel)
            values ('EMPLOYER','owner@example.com','김민석','01012345678',now(),'SEARCH') returning id
            """,Long.class);
        jdbc.update("insert into auth_account(user_id,provider,provider_user_id) values (?,'GOOGLE','employer-subject')",employer);
        jdbc.update("insert into employer_profile(id,position,onboarding_completed_at) values (?,'OWNER',now())",employer);
        workplace=createWorkplace(employer,"1234567890");
    }

    @Test void consentPreservesInformationRevokesEverySessionAndFreshLoginRestores() {
        var before=jdbc.queryForList("select * from workplace");
        var first=tokens.issueTokens(users.findById(employer).orElseThrow());
        var second=tokens.issueTokens(users.findById(employer).orElseThrow());
        String stale=social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,null);
        at(Instant.now().plusMillis(10).truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        var result=processor.request(employer,request(true));
        assertThat(result.cleanupPending()).isFalse();
        assertThat(result.finalizedAt()).isNull();
        assertThat(Duration.between(result.requestedAt(),result.recoveryDeadline())).isEqualTo(Duration.ofDays(30));
        assertThat(jdbc.queryForList("select * from workplace")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from refresh_token",Integer.class)).isZero();
        assertThatThrownBy(() -> jwtDecoder.decode(first.accessToken())).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtDecoder.decode(second.accessToken())).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> social.getResult(stale)).isInstanceOf(WithdrawnAccountException.class);
        assertThatThrownBy(() -> documents.read(employer,1L,"topik")).isInstanceOf(WithdrawnAccountException.class);
        verify(unlink,never()).unlink(any());
        // Model a later fresh login without sleeping or altering the system clock.
        jdbc.update("update user_account set withdrawal_requested_at=now()-interval '1 second' where id=?",employer);
        String fresh=social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,null,"google-refresh");
        var restored=social.getResult(fresh);
        assertThat(restored.response().status().name()).isEqualTo("LOGIN");
        assertThat(users.findById(employer).orElseThrow().isWithdrawn()).isFalse();
        assertThat(jdbc.queryForMap("select employer_recovery_consented,employer_withdrawal_reasons,employer_withdrawal_other_reason from user_account where id=?",employer).values()).containsOnlyNulls();
        assertThat(jdbc.queryForList("select * from workplace")).isEqualTo(before);
        assertThatThrownBy(() -> jwtDecoder.decode(first.accessToken())).isInstanceOf(JwtException.class);
        finalizer.finalizeDue(employer);
        assertThat(users.findById(employer).orElseThrow().getWithdrawalFinalizedAt()).isNull();
    }

    @Test void noConsentFinalizesAndPurgesOwnedFieldsWithoutThreeYearRetention() {
        seedOwnedInformation();
        long other=jdbc.queryForObject("insert into user_account(role,email) values ('EMPLOYER','other@example.com') returning id",Long.class);
        createWorkplace(other,"9999999999");
        var otherBefore=jdbc.queryForList("select * from workplace where employer_user_id=?",other);
        var result=processor.request(employer,request(false));
        assertThat(result.recoveryDeadline()).isNull();
        assertThat(result.finalizedAt()).isNotNull();
        assertThat(result.cleanupPending()).isFalse();
        var user=users.findById(employer).orElseThrow();
        assertThat(user.canRestore(clock.instant())).isFalse();
        assertThat(user.getWithdrawalRetainUntil()).isEqualTo(user.getWithdrawalFinalizedAt());
        assertThat(user.getRetainedDataPurgedAt()).isEqualTo(user.getWithdrawalFinalizedAt());
        assertThat(jdbc.queryForMap("select name,email,phone_number,phone_verified_at,email_verified_at,acquisition_channel,preferred_language,created_at,employer_withdrawal_reasons,employer_withdrawal_other_reason from user_account where id=?",employer).values()).containsOnlyNulls();
        assertThat(jdbc.queryForMap("select workplace_name,representative_name,business_registration_number,business_registration_file_key,workplace_address,workplace_base_address,workplace_address_detail,latitude,longitude,employee_count_range from workplace where id=?",workplace).values()).containsOnlyNulls();
        assertThat(jdbc.queryForMap("select position,onboarding_completed_at from employer_profile where id=?",employer).values()).containsOnlyNulls();
        for(String table:List.of("auth_account","user_term_agreement","phone_verification","phone_verification_send_attempt","employer_onboarding_attempt"))
            assertThat(jdbc.queryForObject("select count(*) from "+table+" where user_id=?",Integer.class,employer)).as(table).isZero();
        assertThat(jdbc.queryForList("select * from workplace where employer_user_id=?",other)).isEqualTo(otherBefore);
        verify(unlink).unlink(any());
        finalizer.finalizeDue(employer);
        verify(unlink,times(1)).unlink(any());
        assertThat(social.getResult(social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,"owner@example.com")).response().status().name()).isEqualTo("SIGNUP_REQUIRED");
    }

    @Test void unlinkFailureLeavesImmediateAccountUnrestorableAndSchedulerRetries() {
        doThrow(new SocialAuthException(HttpStatus.BAD_GATEWAY,"SOCIAL_UNLINK_FAILED","retry")).when(unlink).unlink(any());
        var result=processor.request(employer,request(false));
        assertThat(result.cleanupPending()).isTrue();
        assertThat(result.finalizedAt()).isNull();
        assertThat(users.findById(employer).orElseThrow().canRestore(clock.instant())).isFalse();
        assertThat(jdbc.queryForObject("select name from user_account where id=?",String.class,employer)).isEqualTo("김민석");
        assertThatThrownBy(() -> social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,null)).isInstanceOf(WithdrawnAccountException.class);
        doNothing().when(unlink).unlink(any());
        scheduler.cleanup();
        assertThat(users.findById(employer).orElseThrow().getWithdrawalFinalizedAt()).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from auth_account where user_id=?",Integer.class,employer)).isZero();
    }

    @Test void exactThirtyDayBoundaryFinalizesAndNeverRestoresAfterDeadline() {
        var result=service.request(employer,request(true));
        var user=users.findById(employer).orElseThrow();
        assertThat(user.canRestore(result.recoveryDeadline().minusNanos(1))).isTrue();
        assertThat(user.canRestore(result.recoveryDeadline())).isFalse();
        at(result.recoveryDeadline().minusNanos(1000));
        scheduler.cleanup();
        assertThat(users.findById(employer).orElseThrow().getWithdrawalFinalizedAt()).isNull();
        at(result.recoveryDeadline());
        scheduler.cleanup();
        assertThat(users.findById(employer).orElseThrow().getWithdrawalFinalizedAt()).isEqualTo(result.recoveryDeadline());
    }

    @Test void expiredRecoveryIsBlockedWhileExternalCleanupStillFails() {
        service.request(employer,request(true));
        jdbc.update("update user_account set withdrawal_requested_at=now()-interval '31 days' where id=?",employer);
        doThrow(new IllegalStateException("temporary error")).when(unlink).unlink(any());
        scheduler.cleanup();
        assertThat(users.findById(employer).orElseThrow().getWithdrawalFinalizedAt()).isNull();
        assertThatThrownBy(() -> social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,null)).isInstanceOf(WithdrawnAccountException.class);
    }

    @Test void completedHiringRelationshipAndOtherUsersRemainUntouched() {
        long student=jdbc.queryForObject("insert into user_account(role,email) values ('STUDENT','student@example.com') returning id",Long.class);
        jdbc.update("insert into student_profile(id,birth_date,nationality,current_region,korean_level) values (?,'2000-01-01','VN','서울','BEGINNER')",student);
        long posting=jdbc.queryForObject("insert into job_posting(workplace_id,status,title) values (?,'CLOSED','바리스타') returning id",Long.class,workplace);
        long batch=jdbc.queryForObject("insert into recommendation_batch(student_profile_id,algorithm_version,input_snapshot,created_at) values (?,'v1','{}',now()) returning id",Long.class,student);
        long rec=jdbc.queryForObject("insert into recommendation(batch_id,job_posting_id,rank,score,created_at) values (?,?,1,80,now()) returning id",Long.class,batch,posting);
        long application=jdbc.queryForObject("insert into application(recommendation_id,student_profile_id,job_posting_id,desired_start_date,snapshot_version,application_snapshot,status,employer_response_deadline,applied_at) values (?,?,?,current_date,1,'{}','COMPLETED',now()+interval '24 hours',now()) returning id",Long.class,rec,student,posting);
        long offer=jdbc.queryForObject("insert into employment_offer(application_id,status,student_response_deadline,offered_at) values (?,'ACCEPTED',now()+interval '24 hours',now()) returning id",Long.class,application);
        jdbc.update("insert into employment_match(employment_offer_id,completed_at) values (?,now())",offer);
        var applications=jdbc.queryForList("select * from application");
        var offers=jdbc.queryForList("select * from employment_offer");
        var matches=jdbc.queryForList("select * from employment_match");
        var profile=jdbc.queryForList("select * from student_profile");
        assertThat(processor.request(employer,request(false)).finalizedAt()).isNotNull();
        assertThat(jdbc.queryForList("select * from application")).isEqualTo(applications);
        assertThat(jdbc.queryForList("select * from employment_offer")).isEqualTo(offers);
        assertThat(jdbc.queryForList("select * from employment_match")).isEqualTo(matches);
        assertThat(jdbc.queryForList("select * from student_profile")).isEqualTo(profile);
        assertThat(jdbc.queryForObject("select workplace_id from job_posting where id=?",Long.class,posting)).isEqualTo(workplace);
    }

    @Test void businessNumberReservedDuringRecoveryAndReleasedOnlyAfterFinalization() {
        long other=jdbc.queryForObject("insert into user_account(role,email) values ('EMPLOYER','other@example.com') returning id",Long.class);
        service.request(employer,request(true));
        assertThatThrownBy(() -> createWorkplace(other,"1234567890")).isInstanceOf(DataIntegrityViolationException.class);
        at(clock.instant().plus(Duration.ofDays(30)));
        finalizer.finalizeDue(employer);
        long fresh=createWorkplace(other,"1234567890");
        assertThat(fresh).isNotEqualTo(workplace);
        assertThat(jdbc.queryForObject("select employer_user_id from workplace where id=?",Long.class,workplace)).isEqualTo(employer);
    }

    @Test void validationRejectsMissingConsentDuplicateReasonsAndInvalidOtherText() throws Exception {
        String token=tokens.issueTokens(users.findById(employer).orElseThrow()).accessToken();
        for(String body:List.of("{}",
                "{\"confirmed\":true,\"reasons\":[\"OTHER\"]}",
                "{\"confirmed\":false,\"retainForRecovery\":true,\"reasons\":[\"NO_LONGER_HIRING\"]}",
                "{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[]}",
                "{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[\"OTHER\"],\"otherReason\":\"   \"}",
                "{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[\"OTHER\",\"OTHER\"],\"otherReason\":\"이유\"}",
                "{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[\"UNKNOWN\"]}",
                "{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[\"OTHER\"],\"otherReason\":\""+"가".repeat(101)+"\"}")) {
            var response=post(token,body);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
        }
        assertThat(users.findById(employer).orElseThrow().isWithdrawn()).isFalse();
        var result=post(token,"{\"confirmed\":true,\"retainForRecovery\":true,\"reasons\":[\"OTHER\",\"DIFFICULT_TO_USE\"],\"otherReason\":\"테스트 사유\"}");
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(result.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(result.headers().allValues("Set-Cookie")).anyMatch(s -> s.contains("refreshToken=") && s.contains("Max-Age=0"));
        assertThat(post(token,"{}").statusCode()).isEqualTo(401);
    }

    @Test void httpImmediateFailureReturns202WithoutAllowingRetryWithOldBearer() throws Exception {
        String token=tokens.issueTokens(users.findById(employer).orElseThrow()).accessToken();
        doThrow(new IllegalStateException("provider failure")).when(unlink).unlink(any());
        var response=post(token,"{\"confirmed\":true,\"retainForRecovery\":false,\"reasons\":[\"NO_LONGER_HIRING\"]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        assertThat(response.body()).contains("\"cleanupPending\":true","\"recoveryDeadline\":null");
        assertThat(post(token,"{}").statusCode()).isEqualTo(401);
    }

    @Test void studentRoleAndMissingAuthenticationAreRejected() throws Exception {
        long student=jdbc.queryForObject("insert into user_account(role,email) values ('STUDENT','student@example.com') returning id",Long.class);
        String body="{\"confirmed\":true,\"retainForRecovery\":false,\"reasons\":[\"NO_LONGER_HIRING\"]}";
        assertThat(post(null,body).statusCode()).isEqualTo(401);
        var response=post(tokens.issueTokens(users.findById(student).orElseThrow()).accessToken(),body);
        assertThat(response.statusCode()).isEqualTo(403);
        finalizer.finalizeDue(student);
        assertThat(users.findById(student).orElseThrow().isWithdrawn()).isFalse();
    }

    @Test void legacyOriginalAndMissingRevocationCredentialsDoNotBeginWithdrawal() {
        doThrow(new SocialAuthException(HttpStatus.CONFLICT,"SOCIAL_REAUTH_REQUIRED","reauth")).when(unlink).requireReady(any());
        assertThatThrownBy(() -> processor.request(employer,request(false))).isInstanceOf(SocialAuthException.class);
        assertThat(users.findById(employer).orElseThrow().isWithdrawn()).isFalse();
        reset(unlink);
        jdbc.update("update workplace set business_registration_file_key='legacy/file.pdf' where id=?",workplace);
        assertThatThrownBy(() -> processor.request(employer,request(false))).isInstanceOf(SocialAuthException.class);
        assertThat(users.findById(employer).orElseThrow().isWithdrawn()).isFalse();
        verify(unlink,never()).unlink(any());
    }

    @Test void googleRevocationTokenIsEncryptedAndNotLostOnNormalRelogin() {
        social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,"owner@example.com","refresh-secret");
        String encrypted=jdbc.queryForObject("select revocation_token from auth_account where user_id=?",String.class,employer);
        assertThat(encrypted).doesNotContain("refresh-secret");
        assertThat(protector.decrypt(encrypted,"GOOGLE:employer-subject")).isEqualTo("refresh-secret");
        social.createSession(AuthProvider.GOOGLE,"employer-subject",MemberRole.EMPLOYER,"owner@example.com",null);
        assertThat(jdbc.queryForObject("select revocation_token from auth_account where user_id=?",String.class,employer)).isEqualTo(encrypted);
    }

    @Test void openApiDocumentsConsentReasonValuesAndBothSuccessfulResponses() throws Exception {
        var response=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/v3/api-docs")).GET().build(),HttpResponse.BodyHandlers.ofString());
        var json=tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.body());
        var responses=json.path("paths").path("/api/employers/me/withdrawal").path("post").path("responses");
        for(String code:List.of("200","202")) assertThat(responses.path(code).path("content").path("application/json").path("schema").path("$ref").asString()).isEqualTo("#/components/schemas/EmployerWithdrawalResponse");
        assertThat(response.body()).contains("retainForRecovery","NO_LONGER_HIRING","NO_SUITABLE_STUDENTS","DIFFICULT_TO_USE","OTHER");
    }

    @Test void migrationKeepsActiveWorkplaceValidationAndStudentRetentionRules() {
        assertThatThrownBy(() -> jdbc.update("update workplace set business_registration_number=null where id=?",workplace)).isInstanceOf(DataIntegrityViolationException.class);
        UserAccount student=new UserAccount("student@example.com",MemberRole.STUDENT);
        student.requestWithdrawal(clock.instant());
        student.finalizeWithdrawal(clock.instant());
        assertThat(student.getWithdrawalRetainUntil()).isEqualTo(clock.instant().atZone(java.time.ZoneId.of("Asia/Seoul")).plusYears(3).toInstant());
        assertThatThrownBy(() -> student.requestEmployerWithdrawal(clock.instant(),false,"OTHER","reason")).isInstanceOf(IllegalStateException.class);
    }

    @Test void overdueEmployersDoNotOccupyTheStudentCleanupBatch() {
        jdbc.update("update user_account set withdrawn_at=now()-interval '31 days', withdrawal_requested_at=now()-interval '31 days', employer_recovery_consented=true where id=?",employer);
        long student=jdbc.queryForObject("insert into user_account(role,email,withdrawn_at,withdrawal_requested_at) values ('STUDENT','student@example.com',now()-interval '31 days',now()-interval '31 days') returning id",Long.class);
        assertThat(users.findTop20ByWithdrawalRequestedAtBeforeAndWithdrawalFinalizedAtIsNullOrderByWithdrawalRequestedAt(clock.instant().minus(Duration.ofDays(30))))
                .extracting(UserAccount::getId).containsExactly(student);
        assertThat(users.findEmployersDueForWithdrawal(clock.instant().minus(Duration.ofDays(30))))
                .extracting(UserAccount::getId).containsExactly(employer);
    }

    @Test void finalizationRemovesSignupPhoneAttemptsOnlyForTheSameSocialIdentity() throws Exception {
        String identity=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest("GOOGLE:employer-subject".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        jdbc.update("insert into phone_verification_send_attempt(signup_identity,phone_number,requested_at) values (?,'01012345678',now()),(?,'01099999999',now())",identity,"a".repeat(64));
        assertThat(processor.request(employer,request(false)).finalizedAt()).isNotNull();
        assertThat(jdbc.queryForList("select signup_identity from phone_verification_send_attempt",String.class)).containsExactly("a".repeat(64));
    }

    private void at(Instant time) { when(clock.instant()).thenReturn(time); when(clock.getZone()).thenReturn(ZoneOffset.UTC); }
    private EmployerWithdrawalRequest request(boolean consent) { return new EmployerWithdrawalRequest(true,consent,List.of(Reason.NO_LONGER_HIRING),null); }
    private long createWorkplace(long owner, String number) {
        return jdbc.queryForObject("""
            insert into workplace(employer_user_id,workplace_name,representative_name,business_registration_number,
                business_type_id,workplace_address,workplace_base_address,workplace_address_detail,latitude,longitude,employee_count_range)
            values (?,'미소식당','김민석',?,1,'서울 1층','서울','1층',37.5,127.0,'UNDER_5') returning id
            """,Long.class,owner,number);
    }
    private void seedOwnedInformation() {
        jdbc.update("insert into user_term_agreement(user_id,term_type_id,is_agreed,agreed_at,term_version) select ?,id,true,now(),'v1' from term_type order by id limit 1",employer);
        jdbc.update("insert into phone_verification(user_id,phone_number,code_hash,expires_at) values (?,'01012345678','hash',now()+interval '5 minutes')",employer);
        jdbc.update("insert into phone_verification_send_attempt(user_id,phone_number,requested_at) values (?,'01012345678',now())",employer);
        jdbc.update("insert into employer_onboarding_attempt(user_id,attempt_id,login_session_id,expires_at) values (?,?,'session',now()+interval '30 minutes')",employer,java.util.UUID.randomUUID());
    }
    private HttpResponse<String> post(String token, String body) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/employers/me/withdrawal"))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if(token!=null) builder.header("Authorization","Bearer "+token);
        return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
}
