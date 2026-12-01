package com.hirelink.domain.student;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.hirelink.domain.auth.support.LoginSessionFixtures;
import com.hirelink.domain.student.client.StudentDocumentStorageClient;
import com.hirelink.support.PostgreSQLIntegrationTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jwt.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY3ODkwMTI=",
        "student-document.cleanup-initial-delay=3600000",
        "student-working-conditions.refresh-enabled=false"})
class EmployerStudentWorkingConditionsIntegrationTest extends PostgreSQLIntegrationTest {
    private static final String ROUTE = "/api/employers/me/matches/{matchId}/working-conditions";
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired JwtEncoder encoder;
    @MockitoBean Clock clock;
    @MockitoBean StudentDocumentStorageClient storage;
    @LocalServerPort int port;
    private final HttpClient client = HttpClient.newHttpClient();
    private long employer;
    private long student;
    private long match;
    private LocalDate today;
    private Instant now;

    @BeforeEach void setup() {
        jdbc.execute("TRUNCATE TABLE user_account, social_auth_session, student_document_cleanup RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO study_program(program_name) VALUES ('학사') ON CONFLICT (program_name) DO NOTHING");
        today = LocalDate.now(KOREA);
        now = today.atTime(12, 0).atZone(KOREA).toInstant();
        reset(clock, storage);
        when(clock.instant()).thenReturn(now);
        when(clock.getZone()).thenReturn(KOREA);
        doAnswer(call -> Clock.fixed(clock.instant(), call.getArgument(0))).when(clock).withZone(any());
        employer = user("EMPLOYER");
        student = user("STUDENT");
        jdbc.update("""
            INSERT INTO student_profile(id,birth_date,nationality,current_region,korean_level,
                onboarding_completed_at,visa_code,study_program_id,hirelink_badge_issued_at)
            VALUES (?,'2000-01-01','VN','서울','INTERMEDIATE',now(),'D-2-2',
                (SELECT id FROM study_program WHERE program_name='학사'),now())
            """, student);
        jdbc.update("""
            INSERT INTO student_registration_verification(user_id,nationality,visa_code,stay_expires_on,card_verified_at,registered_at)
            VALUES (?,'VN','D-2',?,now(),now())
            """, student, today.plusDays(30));
        jdbc.update("""
            INSERT INTO student_enrollment_document(user_id,document_type,object_key,university_name,grade_level,registered_at)
            VALUES (?,'ENROLLMENT',?,'숭실대학교',3,now())
            """, student, "enrollment/" + student + "/original");
        jdbc.update("""
            INSERT INTO student_enrollment_document(user_id,document_type,object_key,average_gpa,academic_year,semester,registered_at)
            VALUES (?,'TRANSCRIPT',?,3.99,2026,'FIRST',now())
            """, student, "transcript/" + student + "/original");
        jdbc.update("""
            INSERT INTO student_enrollment_document(user_id,document_type,object_key,topik_level,registered_at)
            VALUES (?,'TOPIK',?,4,now())
            """, student, "topik/" + student + "/original");
        match = matched(employer);
    }

    @Test void ownerReceivesSameAnalysisAsStudentWithoutChangingHiringOrDocuments() throws Exception {
        var matches = jdbc.queryForList("SELECT * FROM employment_match ORDER BY id");
        var offers = jdbc.queryForList("SELECT * FROM employment_offer ORDER BY id");
        var applications = jdbc.queryForList("SELECT * FROM application ORDER BY id");
        var documents = jdbc.queryForList("SELECT * FROM student_enrollment_document ORDER BY document_type");
        var response = get(path(match), employer);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        var body = mapper.readTree(response.body());
        assertThat(body.path("basicInformation").path("universityName").asString()).isEqualTo("숭실대학교");
        assertThat(body.path("estimate").path("termWeekdays").path("hours").asInt()).isEqualTo(30);
        assertThat(body).isEqualTo(mapper.readTree(get("/api/students/me/working-conditions", student).body()));
        assertThat(body).isEqualTo(stored());
        assertThat(body.path("basicInformation").has("academicState")).isFalse();
        assertThat(response.body()).doesNotContain("objectKey", "registrationNumber", "phoneNumber", "permitStatus");
        assertThat(jdbc.queryForList("SELECT * FROM employment_match ORDER BY id")).isEqualTo(matches);
        assertThat(jdbc.queryForList("SELECT * FROM employment_offer ORDER BY id")).isEqualTo(offers);
        assertThat(jdbc.queryForList("SELECT * FROM application ORDER BY id")).isEqualTo(applications);
        assertThat(jdbc.queryForList("SELECT * FROM student_enrollment_document ORDER BY document_type")).isEqualTo(documents);
        verifyNoInteractions(storage);
    }

    @Test void rejectsAnonymousStudentOtherEmployerAndWithdrawnEmployer() throws Exception {
        error(get(path(match), 0), 401, "UNAUTHORIZED");
        error(get(path(match), student), 403, "FORBIDDEN");
        error(get(path(match), user("EMPLOYER")), 403, "FORBIDDEN");
        error(get(path(0), employer), 400, "INVALID_INPUT");
        jdbc.update("UPDATE user_account SET withdrawn_at=now() WHERE id=?", employer);
        error(get(path(match), employer), 403, "WITHDRAWN_ACCOUNT");
        assertThat(stored().isNull()).isTrue();
    }

    @Test void requiresSpecificActiveMatchNotAnotherEmployersMatchOrPendingApplication() throws Exception {
        long remaining = matched(employer);
        long another = matched(user("EMPLOYER"));
        jdbc.update("UPDATE employment_match SET deleted_at=now() WHERE id=?", match);
        error(get(path(match), employer), 404, "EMPLOYMENT_MATCH_NOT_FOUND");
        error(get(path(another), employer), 403, "FORBIDDEN");
        assertThat(get(path(remaining), employer).statusCode()).isEqualTo(200);
        jdbc.update("DELETE FROM employment_match WHERE id=?", remaining);
        jdbc.update("UPDATE employment_offer SET status='PENDING',responded_at=null");
        jdbc.update("UPDATE application SET status='OFFERED'");
        error(get(path(remaining), employer), 404, "EMPLOYMENT_MATCH_NOT_FOUND");
    }

    @Test void requiresCurrentBadgeIncludingUnexpiredRegistrationAndAllConfirmedDocuments() throws Exception {
        jdbc.update("UPDATE student_registration_verification SET stay_expires_on=? WHERE user_id=?", today, student);
        assertThat(get(path(match), employer).statusCode()).isEqualTo(200);
        jdbc.update("UPDATE student_registration_verification SET stay_expires_on=? WHERE user_id=?", today.minusDays(1), student);
        error(get(path(match), employer), 403, "ACTIVE_BADGE_REQUIRED");
        jdbc.update("DELETE FROM student_registration_verification WHERE user_id=?", student);
        error(get(path(match), employer), 403, "ACTIVE_BADGE_REQUIRED");
        jdbc.update("""
            INSERT INTO student_registration_verification(user_id,nationality,visa_code,stay_expires_on,card_verified_at,registered_at)
            VALUES (?,'VN','D-2',?,now(),now())
            """, student, today.plusDays(30));
        for (String kind : List.of("ENROLLMENT", "TRANSCRIPT", "TOPIK")) {
            String objectKey = jdbc.queryForObject("SELECT object_key FROM student_enrollment_document WHERE user_id=? AND document_type=?", String.class, student, kind);
            jdbc.update("UPDATE student_enrollment_document SET object_key=null,registered_at=null WHERE user_id=? AND document_type=?", student, kind);
            error(get(path(match), employer), 403, "ACTIVE_BADGE_REQUIRED");
            jdbc.update("UPDATE student_enrollment_document SET object_key=?,registered_at=now() WHERE user_id=? AND document_type=?", objectKey, student, kind);
        }
        jdbc.update("UPDATE student_profile SET hirelink_badge_issued_at=null WHERE id=?", student);
        error(get(path(match), employer), 403, "ACTIVE_BADGE_REQUIRED");
    }

    @Test void latestConfirmedValuesOverrideProfileCacheAndDraftAndKeepSharedWeeklyLimit() throws Exception {
        assertThat(get(path(match), employer).statusCode()).isEqualTo(200);
        jdbc.update("UPDATE student_profile SET university_name='다른학교',grade_level=1,topik_level=6,previous_semester_gpa=4.5 WHERE id=?", student);
        jdbc.update("UPDATE student_enrollment_document SET topik_level=3,draft_topik_level=6 WHERE user_id=? AND document_type='TOPIK'", student);
        var response = get(path(match), employer);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var body = mapper.readTree(response.body());
        assertThat(body.path("basicInformation").path("gradeLevel").asInt()).isEqualTo(3);
        assertThat(body.path("basicInformation").path("topikLevel").asInt()).isEqualTo(3);
        assertThat(body.path("estimate").path("combinedWeeklyLimitHours").asInt()).isEqualTo(10);
        for (String period : List.of("termWeekdays", "weekendsAndHolidays", "vacations")) {
            assertThat(body.path("estimate").path(period).path("type").asString()).isEqualTo("SHARED_WEEKLY_LIMIT");
            assertThat(body.path("estimate").path(period).path("hours").isNull()).isTrue();
        }
        assertThat(body).isEqualTo(stored());
    }

    @Test void unavailableDataAndCatalogReturnExplicitErrorsInsteadOfStaleSnapshot() throws Exception {
        assertThat(get(path(match), employer).statusCode()).isEqualTo(200);
        var before = stored();
        jdbc.update("UPDATE student_profile SET study_program_id=null WHERE id=?", student);
        var incomplete = get(path(match), employer);
        error(incomplete, 409, "WORKING_CONDITIONS_DATA_INCOMPLETE");
        assertThat(incomplete.headers().firstValue("Cache-Control")).contains("no-store");
        jdbc.update("UPDATE student_profile SET study_program_id=(SELECT id FROM study_program WHERE program_name='학사') WHERE id=?", student);
        when(clock.instant()).thenReturn(Instant.parse("2026-11-22T03:00:00Z"));
        error(get(path(match), employer), 503, "ACCREDITED_UNIVERSITY_LIST_UNAVAILABLE");
        assertThat(stored()).isEqualTo(before);
    }

    @Test void studentWithdrawalUsesExistingDocumentAccessBoundaryAndRestoration() throws Exception {
        Timestamp requested = Timestamp.from(now.minusSeconds(30L * 86400));
        jdbc.update("UPDATE user_account SET withdrawn_at=?,withdrawal_requested_at=? WHERE id=?", requested, requested, student);
        when(clock.instant()).thenReturn(now.minusNanos(1000));
        assertThat(get(path(match), employer).statusCode()).isEqualTo(200);
        when(clock.instant()).thenReturn(now);
        error(get(path(match), employer), 403, "FORBIDDEN");
        jdbc.update("UPDATE user_account SET withdrawn_at=null,withdrawal_requested_at=null WHERE id=?", student);
        assertThat(get(path(match), employer).statusCode()).isEqualTo(200);
        jdbc.update("UPDATE user_account SET withdrawn_at=now() WHERE id=?", student);
        error(get(path(match), employer), 403, "FORBIDDEN");
        jdbc.update("UPDATE user_account SET withdrawal_requested_at=now(),withdrawal_finalized_at=now(),withdrawal_retain_until=now()+interval '3 years' WHERE id=?", student);
        error(get(path(match), employer), 403, "FORBIDDEN");
    }

    @Test void openApiDocumentsSharedSchemaExampleAndErrors() throws Exception {
        var docs = mapper.readTree(get("/v3/api-docs", 0).body());
        var operation = docs.path("paths").path(ROUTE).path("get");
        assertThat(operation.isMissingNode()).isFalse();
        assertThat(operation.has("requestBody")).isFalse();
        var success = operation.path("responses").path("200").path("content").path("application/json");
        assertThat(success.path("schema").path("$ref").asString()).endsWith("/StudentWorkingConditionsResponse");
        assertThat(success.path("examples").size()).isEqualTo(1);
        for (String status : List.of("400", "401", "403", "404", "409", "503")) {
            assertThat(operation.path("responses").path(status).path("content").path("application/json")
                    .path("schema").path("$ref").asString()).endsWith("/ErrorResponse");
        }
    }

    private long user(String role) {
        return jdbc.queryForObject("INSERT INTO user_account(role,email,name) VALUES (?,?,'테스트') RETURNING id",
                Long.class, role, UUID.randomUUID() + "@example.com");
    }

    private long matched(long owner) {
        long workplace = jdbc.queryForObject("INSERT INTO workplace(employer_user_id,workplace_name,representative_name,business_registration_file_key,business_registration_number,business_type_id,workplace_address,latitude,longitude,employee_count_range) VALUES (?,'사업장','대표','test/cert.pdf',?,1,'서울',37.12,127.12,'UNDER_5') RETURNING id", Long.class, owner, String.format("%010d", owner*1000 + jdbc.queryForObject("SELECT count(*) FROM workplace", Long.class)));
        long posting = jdbc.queryForObject("INSERT INTO job_posting(workplace_id,title,wage_type,wage_amount,status) VALUES (?,'공고','HOURLY',12500,'CLOSED') RETURNING id", Long.class, workplace);
        long batch = jdbc.queryForObject("INSERT INTO recommendation_batch(student_profile_id,algorithm_version,input_snapshot,created_at) VALUES (?,'v1','{}'::jsonb,now()) RETURNING id", Long.class, student);
        long recommendation = jdbc.queryForObject("INSERT INTO recommendation(batch_id,job_posting_id,rank,score,reason_json,created_at) VALUES (?,?,1,90.0,'{}'::jsonb,now()) RETURNING id", Long.class, batch, posting);
        long application = jdbc.queryForObject("INSERT INTO application(recommendation_id,student_profile_id,job_posting_id,desired_start_date,snapshot_version,application_snapshot,status,employer_response_deadline,applied_at) VALUES (?,?,?,'2030-01-02',1,'{}'::jsonb,'COMPLETED',now(),now()) RETURNING id", Long.class, recommendation, student, posting);
        long offer = jdbc.queryForObject("INSERT INTO employment_offer(application_id,status,student_response_deadline,offered_at,responded_at) VALUES (?,'ACCEPTED',now(),now(),now()) RETURNING id", Long.class, application);
        return jdbc.queryForObject("INSERT INTO employment_match(employment_offer_id,completed_at) VALUES (?,now()) RETURNING id", Long.class, offer);
    }

    private String path(long matchId) { return ROUTE.replace("{matchId}", Long.toString(matchId)); }

    private JsonNode stored() {
        String value = jdbc.queryForObject("SELECT working_conditions::text FROM student_profile WHERE id=?", String.class, student);
        return mapper.readTree(value == null ? "null" : value);
    }

    private HttpResponse<String> get(String path, long viewer) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (viewer != 0) { request.header("Authorization", "Bearer " + token(viewer)); }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String token(long id) {
        Instant issued = Instant.now();
        String role = jdbc.queryForObject("SELECT role FROM user_account WHERE id=?", String.class, id);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), JwtClaimsSet.builder()
                .claim("sid", LoginSessionFixtures.create(jdbc, id)).issuer("hirelink").subject(Long.toString(id))
                .issuedAt(issued).notBefore(issued).expiresAt(issued.plusSeconds(3600)).id(UUID.randomUUID().toString())
                .claim("role", role).claim("token_type", "access").build())).getTokenValue();
    }

    private void error(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        var body = mapper.readTree(response.body());
        assertThat(body.path("code").asString()).isEqualTo(code);
        assertThat(body.size()).isEqualTo(2);
    }
}
