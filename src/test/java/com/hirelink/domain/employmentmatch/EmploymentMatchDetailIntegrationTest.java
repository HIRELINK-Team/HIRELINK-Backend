package com.hirelink.domain.employmentmatch;

import com.hirelink.domain.auth.support.LoginSessionFixtures;
import com.hirelink.support.PostgreSQLIntegrationTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.hirelink.global.exception.ProfileImageAccessException;
import com.hirelink.global.storage.SupabaseStorageClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmploymentMatchDetailIntegrationTest extends PostgreSQLIntegrationTest {

	private static final String TEST_JWT_SECRET = createTestSigningKey();
	private static final Instant MATCHED_AT = Instant.parse("2026-11-01T03:00:00.123456Z");
	private static final Instant QUERY_TIME = Instant.parse("2030-01-31T00:00:00Z");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("jwt.secret", () -> TEST_JWT_SECRET);
	}

	@LocalServerPort
	private int port;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private ObjectMapper mapper;
	@Autowired
	private JwtEncoder jwtEncoder;
	@MockitoBean
	private SupabaseStorageClient storageClient;
	@MockitoBean
	private Clock clock;
	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	@BeforeEach
	void clearTestDatabase() {
		when(clock.instant()).thenReturn(QUERY_TIME);
		jdbc.execute("TRUNCATE TABLE student_enrollment_document, student_document_cleanup, employment_popup_notification, employment_match, employment_offer, application, recommendation, recommendation_batch, "
				+ "employer_profile, student_preferred_job, student_preferred_work_time, student_preferred_location, "
				+ "student_job_preference, student_priority, job_posting_work_time, job_posting, workplace, student_career, "
				+ "student_profile, user_term_agreement, phone_verification, phone_verification_send_attempt, "
				+ "refresh_token, auth_account, student_registration_verification, user_account RESTART IDENTITY");
	}

	@Test
	void studentReadsSnapshotConditionsAndCurrentEmployerContactWithoutStudentDetailOrStateChanges() throws Exception {
		Fixture fixture = createCompletedMatch();
		Map<String, Object> applicationBefore = row("application", fixture.applicationId());
		Map<String, Object> offerBefore = row("employment_offer", fixture.offerId());
		Map<String, Object> matchBefore = row("employment_match", fixture.matchId());

		HttpResponse<String> response = get(token(fixture.studentId(), "STUDENT"), fixture.matchId());

		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
		JsonNode body = mapper.readTree(response.body());
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("matchId", "applicationId", "offerId",
				"jobPostingId", "jobTitle", "workplaceName", "workplaceAddress", "wageType", "wageAmount",
				"workTimes", "desiredStartDate", "matchedAt", "studentDataMasked", "contact", "student");
		assertThat(body.path("matchId").asLong()).isEqualTo(fixture.matchId());
		assertThat(body.path("applicationId").asLong()).isEqualTo(fixture.applicationId());
		assertThat(body.path("offerId").asLong()).isEqualTo(fixture.offerId());
		assertThat(body.path("jobPostingId").asLong()).isEqualTo(fixture.jobPostingId());
		assertThat(body.path("jobTitle").asString()).isEqualTo("지원 당시 공고");
		assertThat(body.path("workplaceName").asString()).isEqualTo("지원 당시 사업장");
		assertThat(body.path("workplaceAddress").asString()).isEqualTo("서울 마포구 지원로 1");
		assertThat(body.path("wageType").asString()).isEqualTo("HOURLY");
		assertThat(body.path("wageAmount").asInt()).isEqualTo(12500);
		assertThat(body.path("workTimes").size()).isEqualTo(1);
		assertThat(body.path("workTimes").get(0).path("dayOfWeek").asString()).isEqualTo("MON");
		assertThat(body.path("workTimes").get(0).path("startTime").asString()).isEqualTo("09:00");
		assertThat(body.path("workTimes").get(0).path("endTime").asString()).isEqualTo("18:00");
		assertThat(body.path("desiredStartDate").asString()).isEqualTo("2026-11-10");
		assertThat(Instant.parse(body.path("matchedAt").asString())).isEqualTo(MATCHED_AT);
		assertThat(body.path("contact").path("name").asString()).isEqualTo("현재 사업주");
		assertThat(body.path("contact").path("phoneNumber").asString()).isEqualTo("010-2222-2222");
		assertThat(body.path("student").isNull()).isTrue();
		assertThat(row("application", fixture.applicationId())).isEqualTo(applicationBefore);
		assertThat(row("employment_offer", fixture.offerId())).isEqualTo(offerBefore);
		assertThat(row("employment_match", fixture.matchId())).isEqualTo(matchBefore);
		verifyNoInteractions(storageClient);
	}

	@Test
	void employerDetailMasksAtAndAfterDeadlineWithoutFinalizationOrStateChanges() throws Exception {
		Fixture fixture = createCompletedMatch();
		when(storageClient.createSignedUrl("profiles/current-student.png")).thenReturn("https://storage.example/profile");
		Map<String, Object> applicationBefore = row("application", fixture.applicationId());
		Map<String, Object> offerBefore = row("employment_offer", fixture.offerId());
		Map<String, Object> matchBefore = row("employment_match", fixture.matchId());

		setWithdrawal(fixture.studentId(), QUERY_TIME.minus(Duration.ofDays(30)).plusSeconds(1));
		JsonNode visible = mapper.readTree(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()).body());
		assertThat(visible.path("studentDataMasked").asBoolean()).isFalse();
		assertThat(visible.path("contact").path("phoneNumber").asString()).isEqualTo("010-1111-1111");
		assertThat(visible.path("student").path("profileImageUrl").isTextual()).isTrue();
		assertThat(visible.path("student").path("joinedDate").isTextual()).isTrue();
		assertThat(visible.path("student").path("age").isInt()).isTrue();

		setWithdrawal(fixture.studentId(), QUERY_TIME.minus(Duration.ofDays(30)));
		clearInvocations(storageClient);
		JsonNode exactBoundary = body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200);
		assertMaskedDetail(exactBoundary, fixture);
		assertThat(jdbc.queryForObject("select withdrawal_finalized_at from user_account where id = ?", Object.class,
				fixture.studentId())).isNull();

		setWithdrawal(fixture.studentId(), QUERY_TIME.minus(Duration.ofDays(30)).minusSeconds(1));
		assertMaskedDetail(body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200), fixture);
		verifyNoInteractions(storageClient);
		assertThat(row("application", fixture.applicationId())).isEqualTo(applicationBefore);
		assertThat(row("employment_offer", fixture.offerId())).isEqualTo(offerBefore);
		assertThat(row("employment_match", fixture.matchId())).isEqualTo(matchBefore);
	}

	@Test
	void employerReadsSnapshotStudentDetailWithCurrentStudentContactAndProfileImage() throws Exception {
		Fixture fixture = createCompletedMatch();
		activateBadge(fixture.studentId());
		String imageUrl = "https://storage.example.com/current-profile?token=test";
		when(storageClient.createSignedUrl("profiles/current-student.png")).thenReturn(imageUrl);

		HttpResponse<String> response = get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId());

		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		JsonNode body = mapper.readTree(response.body());
		assertThat(body.path("contact").path("name").asString()).isEqualTo("현재 유학생");
		assertThat(body.path("contact").path("phoneNumber").asString()).isEqualTo("010-1111-1111");
		JsonNode student = body.path("student");
		assertThat(student.propertyNames()).containsExactlyInAnyOrder("name", "profileImageUrl", "profileImageNumber", "nationality",
				"visaType", "topikLevel", "joinedDate", "age", "hirelinkBadgeActive");
		assertThat(student.path("name").asString()).isEqualTo("지원 당시 유학생");
		assertThat(student.path("profileImageUrl").asString()).isEqualTo(imageUrl);
		assertThat(student.path("profileImageNumber").asInt()).isBetween(1, 20);
		assertThat(student.path("nationality").asString()).isEqualTo("VN");
		assertThat(student.path("visaType").asString()).isEqualTo("D-2-2");
		assertThat(student.path("topikLevel").asInt()).isEqualTo(4);
		assertThat(student.path("joinedDate").isTextual()).isTrue();
		assertThat(student.path("age").asInt()).isEqualTo(30);
		assertThat(student.path("hirelinkBadgeActive").asBoolean()).isTrue();

		jdbc.update("update student_registration_verification set stay_expires_on='2020-01-01' where user_id=?",
				fixture.studentId());
		JsonNode expired = body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200).path("student");
		assertThat(expired.path("hirelinkBadgeActive").asBoolean()).isFalse();
	}

	@Test
	void employerReadsKoreanJoinedDateAndAgeAcrossBirthday() throws Exception {
		Fixture fixture = createCompletedMatch();
		jdbc.update("update user_account set created_at = ? where id = ?",
				OffsetDateTime.parse("2026-11-14T14:59:59Z"), fixture.studentId());
		jdbc.update("update student_profile set birth_date = ? where id = ?",
				java.time.LocalDate.of(2000, 2, 1), fixture.studentId());

		when(clock.instant()).thenReturn(Instant.parse("2030-01-31T14:59:59Z"));
		JsonNode before = body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200).path("student");
		assertThat(before.path("joinedDate").asString()).isEqualTo("2026-11-14");
		assertThat(before.path("age").asInt()).isEqualTo(29);
		assertThat(before.has("birthDate")).isFalse();

		jdbc.update("update user_account set created_at = ? where id = ?",
				OffsetDateTime.parse("2026-11-14T15:00:00Z"), fixture.studentId());
		when(clock.instant()).thenReturn(Instant.parse("2030-01-31T15:00:00Z"));
		JsonNode after = body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200).path("student");
		assertThat(after.path("joinedDate").asString()).isEqualTo("2026-11-15");
		assertThat(after.path("age").asInt()).isEqualTo(30);
	}

	@Test
	void employerReceivesNullAgeWhenBirthDateIsMissing() throws Exception {
		Fixture fixture = createCompletedMatch();
		jdbc.update("""
				update student_profile set birth_date = null, nationality = null, current_region = null,
				korean_level = null, visa_code = null, university_name = null, enrollment_start_date = null,
				study_program_id = null, grade_level = null, academic_state = null, topik_level = null,
				stay_start_date = null, stay_expiration_date = null, profile_image_key = null,
				certification_prompt_dismissed_at = null, hirelink_badge_issued_at = null,
				working_conditions = null, onboarding_completed_at = null, previous_semester_gpa = null,
				retained_data_purged_at = now() where id = ?
				""", fixture.studentId());

		JsonNode student = body(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()), 200).path("student");
		assertThat(student.path("age").isNull()).isTrue();
		assertThat(student.path("joinedDate").isTextual()).isTrue();
		assertThat(student.has("birthDate")).isFalse();
	}

	@Test
	void blocksUnrelatedStudentsAndEmployersAndReturnsNotFoundForMissingMatch() throws Exception {
		Fixture fixture = createCompletedMatch();
		long otherStudent = createStudent("제삼자 유학생", "01033333333");
		long otherEmployer = createUser("EMPLOYER", "다른 사업주", "01044444444");

		assertError(get(token(otherStudent, "STUDENT"), fixture.matchId()), 403, "FORBIDDEN");
		assertError(get(token(otherEmployer, "EMPLOYER"), fixture.matchId()), 403, "FORBIDDEN");
		assertError(get(token(fixture.studentId(), "STUDENT"), 99999), 404, "EMPLOYMENT_MATCH_NOT_FOUND");
		verifyNoInteractions(storageClient);
	}

	@Test
	void validatesAuthenticationAndPositiveMatchId() throws Exception {
		Fixture fixture = createCompletedMatch();

		assertError(get(null, fixture.matchId()), 401, "UNAUTHORIZED");
		assertError(get(token(fixture.studentId(), "STUDENT"), 0), 400, "INVALID_INPUT");
		verifyNoInteractions(storageClient);
	}

	@Test
	void returnsServerErrorWhenCurrentProfileImageCannotBeSignedWithoutChangingState() throws Exception {
		Fixture fixture = createCompletedMatch();
		Map<String, Object> applicationBefore = row("application", fixture.applicationId());
		Map<String, Object> offerBefore = row("employment_offer", fixture.offerId());
		Map<String, Object> matchBefore = row("employment_match", fixture.matchId());
		when(storageClient.createSignedUrl("profiles/current-student.png"))
				.thenThrow(new ProfileImageAccessException());

		assertError(get(token(fixture.employerId(), "EMPLOYER"), fixture.matchId()),
				500, "INTERNAL_SERVER_ERROR");
		assertThat(row("application", fixture.applicationId())).isEqualTo(applicationBefore);
		assertThat(row("employment_offer", fixture.offerId())).isEqualTo(offerBefore);
		assertThat(row("employment_match", fixture.matchId())).isEqualTo(matchBefore);
	}

	private Fixture createCompletedMatch() throws Exception {
		long student = createStudent("현재 유학생", "01011111111");
		jdbc.update("""
				update student_profile set nationality = 'US', visa_code = 'D-4-1', topik_level = 6,
				profile_image_key = 'profiles/current-student.png' where id = ?
				""", student);
		long employer = createUser("EMPLOYER", "현재 사업주", "01022222222");
		long workplace = jdbc.queryForObject("""
				insert into workplace(employer_user_id, workplace_name, representative_name,
				business_registration_file_key, business_registration_number, business_type_id,
				workplace_address, latitude, longitude, employee_count_range)
				values (?, '현재 사업장', '현재 대표자', 'test/certificate.pdf', ?, 1,
				'서울 강남구 변경로 2', 37.1234567, 127.1234567, 'UNDER_5') returning id
				""", Long.class, employer, "TEST-" + UUID.randomUUID().toString().substring(0, 8));
		long posting = jdbc.queryForObject("""
				insert into job_posting(workplace_id, title, wage_type, wage_amount, status)
				values (?, '현재 공고', 'MONTHLY', 3000000, 'CLOSED') returning id
				""", Long.class, workplace);
		jdbc.update("""
				insert into job_posting_work_time(job_posting_id, day_of_week, start_time, end_time)
				values (?, 'TUESDAY', '10:00', '19:00')
				""", posting);
		long batch = jdbc.queryForObject("""
				insert into recommendation_batch(student_profile_id, algorithm_version, input_snapshot, created_at)
				values (?, 'v1', '{}'::jsonb, now()) returning id
				""", Long.class, student);
		long recommendation = jdbc.queryForObject("""
				insert into recommendation(batch_id, job_posting_id, rank, score, reason_json, created_at)
				values (?, ?, 1, 90.00, '{}'::jsonb, now()) returning id
				""", Long.class, batch, posting);
		String snapshot = mapper.writeValueAsString(Map.of(
				"version", 1,
				"student", Map.of("studentProfileId", student, "name", "지원 당시 유학생",
						"nationality", "VN", "visaCode", "D-2-2", "topikLevel", 4,
						"profileImageKey", "profiles/snapshot-student.png"),
				"jobPosting", Map.of("jobPostingId", posting, "title", "지원 당시 공고",
						"workplaceName", "지원 당시 사업장", "workplaceAddress", "서울 마포구 지원로 1",
						"wageType", "HOURLY", "wageAmount", 12500,
						"workTimes", List.of(Map.of("dayOfWeek", "MON", "startTime", "09:00",
								"endTime", "18:00"))),
				"recommendation", Map.of("recommendationId", recommendation)));
		long application = jdbc.queryForObject("""
				insert into application(recommendation_id, student_profile_id, job_posting_id, desired_start_date,
				snapshot_version, application_snapshot, status, employer_response_deadline, applied_at)
				values (?, ?, ?, '2026-11-10', 1, cast(? as jsonb), 'COMPLETED', now(), now()) returning id
				""", Long.class, recommendation, student, posting, snapshot);
		long offer = jdbc.queryForObject("""
				insert into employment_offer(application_id, status, student_response_deadline, offered_at, responded_at)
				values (?, 'ACCEPTED', now(), now(), ?) returning id
				""", Long.class, application, OffsetDateTime.ofInstant(MATCHED_AT, ZoneOffset.UTC));
		long match = jdbc.queryForObject("""
				insert into employment_match(employment_offer_id, completed_at) values (?, ?) returning id
				""", Long.class, offer, OffsetDateTime.ofInstant(MATCHED_AT, ZoneOffset.UTC));
		return new Fixture(student, employer, posting, application, offer, match);
	}

	private long createStudent(String name, String phoneNumber) {
		long student = createUser("STUDENT", name, phoneNumber);
		jdbc.update("""
				insert into student_profile(id, birth_date, nationality, current_region, korean_level)
				values (?, '2000-01-01', 'KR', '서울', 'INTERMEDIATE')
				""", student);
		return student;
	}

	private long createUser(String role, String name, String phoneNumber) {
		long id = jdbc.queryForObject("""
				insert into user_account(email, role, name) values (?, ?, ?) returning id
				""", Long.class, UUID.randomUUID() + "@example.com", role, name);
		jdbc.update("update user_account set phone_number = ?, phone_verified_at = now() where id = ?",
				phoneNumber, id);
		return id;
	}

	private void activateBadge(long student) {
		jdbc.update("update student_profile set hirelink_badge_issued_at=now() where id=?", student);
		jdbc.update("insert into student_registration_verification(user_id,nationality,visa_code,stay_expires_on,card_verified_at,registered_at) values (?,'VN','D-2','2099-01-01',now(),now())", student);
		jdbc.update("insert into student_enrollment_document(user_id,document_type,object_key,university_name,grade_level,registered_at) values (?,'ENROLLMENT',?,'학교',2,now())", student, "enrollment/" + student + "/file");
		jdbc.update("insert into student_enrollment_document(user_id,document_type,object_key,average_gpa,academic_year,semester,registered_at) values (?,'TRANSCRIPT',?,4.0,2026,'FIRST',now())", student, "transcript/" + student + "/file");
		jdbc.update("insert into student_enrollment_document(user_id,document_type,object_key,topik_level,registered_at) values (?,'TOPIK',?,4,now())", student, "topik/" + student + "/file");
	}

	private Map<String, Object> row(String table, long id) {
		return jdbc.queryForMap("select * from " + table + " where id = ?", id);
	}

	private void assertMaskedDetail(JsonNode body, Fixture fixture) {
		assertThat(body.path("studentDataMasked").asBoolean()).isTrue();
		assertThat(body.path("contact").isNull()).isTrue();
		assertThat(body.path("student").isNull()).isTrue();
		assertThat(body.path("desiredStartDate").isNull()).isTrue();
		assertThat(body.path("matchId").asLong()).isEqualTo(fixture.matchId());
		assertThat(body.path("applicationId").asLong()).isEqualTo(fixture.applicationId());
		assertThat(body.path("offerId").asLong()).isEqualTo(fixture.offerId());
		assertThat(body.path("matchedAt").isTextual()).isTrue();
		assertThat(body.path("jobTitle").asString()).isEqualTo("지원 당시 공고");
	}

	private void setWithdrawal(long student, Instant requestedAt) {
		jdbc.update("update user_account set withdrawn_at = ?, withdrawal_requested_at = ?, withdrawal_finalized_at = null where id = ?",
				OffsetDateTime.ofInstant(requestedAt, ZoneOffset.UTC),
				OffsetDateTime.ofInstant(requestedAt, ZoneOffset.UTC), student);
	}

	private JsonNode body(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return mapper.readTree(response.body());
	}

	private HttpResponse<String> get(String token, long matchId) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(
				URI.create("http://localhost:" + port + "/api/matches/" + matchId))
				.timeout(Duration.ofSeconds(15)).GET();
		if (token != null) {
			request.header("Authorization", "Bearer " + token);
		}
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private String token(long userId, String role) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder().claim("sid", LoginSessionFixtures.create(jdbc, userId)).issuer("hirelink").subject(Long.toString(userId))
				.issuedAt(now).notBefore(now).expiresAt(now.plusSeconds(3600)).id(UUID.randomUUID().toString())
				.claim("role", role).claim("token_type", "access").build();
		return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
				.getTokenValue();
	}

	private void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = mapper.readTree(response.body());
		assertThat(body.path("code").asString()).isEqualTo(code);
		assertThat(body.size()).isEqualTo(2);
	}

	private record Fixture(long studentId, long employerId, long jobPostingId, long applicationId,
			long offerId, long matchId) {
	}

	private static String createTestSigningKey() {
		byte[] bytes = new byte[32];
		new SecureRandom().nextBytes(bytes);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
