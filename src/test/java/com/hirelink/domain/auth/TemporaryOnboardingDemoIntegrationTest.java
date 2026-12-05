package com.hirelink.domain.auth;

import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.hirelink.domain.auth.client.ApickRegistrationClient;
import com.hirelink.domain.auth.client.RegistrationOcrClient;
import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.auth.service.*;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.global.sms.*;
import com.hirelink.support.PostgreSQLIntegrationTest;
import com.hirelink.temporarydemo.TemporaryOnboardingDemoReset;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class TemporaryOnboardingDemoIntegrationTest extends PostgreSQLIntegrationTest {
    private static final String DEMO="/api/auth/social/demo/registration";
    private static final ObjectMapper JSON=new ObjectMapper();
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource source;
    @Autowired SocialAuthService auth;
    @Autowired RegistrationCipher cipher;
    @MockitoBean RegistrationOcrClient ocr;
    @MockitoBean ApickRegistrationClient apick;
    @MockitoBean SmsSender sms;
    CookieManager cookies;
    HttpClient browser;
    String csrf;
	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(new byte[32]));
		registry.add("auth.cookie.secure", () -> false);
		registry.add("auth.social.enabled", () -> true);
		registry.add("auth.social.callback-base-url", () -> "http://localhost");
		registry.add("auth.social.frontend-redirect-uri", () -> "http://localhost/social/callback");
		registry.add("registration-verification.enabled", () -> true);
		registry.add("registration-verification.encryption-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
		for (String provider : new String[]{"google", "kakao"}) {
			registry.add("auth.social." + provider + ".client-id", () -> "test-client");
			registry.add("auth.social." + provider + ".client-secret", () -> "test-secret");
		}
	}

	private static final String FULL_REQUEST = """
			{
			  "birthDate":"2000-03-14", "currentRegion":"서울 마포구", "koreanLevel":"INTERMEDIATE",
			  "careers":[{"careerName":"카페", "startMonth":"2025-01", "endMonth":"2025-06", "description":"음료 제조"}],
			  "studyProgram":"BACHELOR",
			  "matchingPreferences":{
			    "businessTypeFlexible":false,
			    "preferredJobs":[{"businessTypeId":1},{"businessTypeId":8,"otherJobName":"영화관"}],
			    "preferredWorkTimes":[
			      {"dayOfWeek":"MON","startTime":"22:00","endTime":"00:00"},
			      {"dayOfWeek":"TUE","startTime":"00:00","endTime":"02:00"}],
			    "preferredLocation":{"locationName":"강남역","latitude":37.4979,"longitude":127.0276,"radiusM":700},
			    "priorities":[{"criterionId":1,"priorityOrder":1},{"criterionId":2,"priorityOrder":2},
			      {"criterionId":3,"priorityOrder":3},{"criterionId":4,"priorityOrder":4}]
			  }
			}
			""";


    @BeforeEach void setup() throws Exception {
        jdbc.execute("truncate table temporary_onboarding_demo, user_account, social_auth_session restart identity cascade");
        jdbc.execute("delete from student_document_cleanup");
        jdbc.execute("INSERT INTO study_program(program_name) VALUES ('전문학사'),('학사'),('석사'),('박사'),('교환학생') ON CONFLICT (program_name) DO NOTHING");
        jdbc.update("update term_type set current_version='v1'");
        cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        browser=HttpClient.newBuilder().cookieHandler(cookies).build();
        csrf=JSON.readTree(send("GET","/api/auth/csrf",null,null,true).body()).path("token").asString();
    }
    @AfterEach void cleanup() {
        jdbc.execute("delete from temporary_onboarding_demo");
        jdbc.update("update term_type set current_version='v1'");
    }

    @ParameterizedTest
    @CsvSource({"GOOGLE,STUDENT,other@example.com", "KAKAO,STUDENT,hirelink04@gmail.com", "GOOGLE,EMPLOYER,hirelink04@gmail.com", "GOOGLE,STUDENT,NULL"})
    void ordinaryAccountsCannotUseDemo(String provider,String role,String email) throws Exception {
        session(AuthProvider.valueOf(provider),MemberRole.valueOf(role),"NULL".equals(email)?null:email,"refresh");
        assertThat(JSON.readTree(send("GET",DEMO,null,null,true).body()).path("available").asBoolean()).isFalse();
        assertError(send("POST",DEMO,null,null,true),403,"DEMO_NOT_ALLOWED");
        assertThat(count("temporary_onboarding_demo")).isZero();
        assertThat(count("social_signup_registration")).isZero();
        verifyNoInteractions(ocr,apick,sms);
    }

    @Test void requiresCookieConsentAndCsrfAndDoesNotCreateMember() throws Exception {
        assertError(send("GET",DEMO,null,null,true),401,"INVALID_SOCIAL_SESSION");
        demoSession("refresh");
        assertThat(JSON.readTree(send("GET",DEMO,null,null,true).body()).path("available").asBoolean()).isTrue();
        assertError(send("POST",DEMO,null,null,false),403,"INVALID_CSRF_TOKEN");
        assertError(send("POST",DEMO,null,null,true),400,"REQUIRED_TERMS_NOT_AGREED");
        agree();
        Object expires=jdbc.queryForObject("select expires_at from social_auth_session",Object.class);
        var response=send("POST",DEMO,null,null,true);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(JSON.readTree(response.body()).path("cardVerified").asBoolean()).isTrue();
        assertThat(JSON.readTree(response.body()).path("requiresStayDocument").asBoolean()).isFalse();
        assertThat(JSON.readTree(response.body()).path("stayExpiresOn").asString()).isEqualTo("2027-12-31");
        assertThat(JSON.readTree(response.body()).path("issueDate").asString()).isEqualTo("2024-01-01");
        assertThat(JSON.readTree(response.body()).path("reportDate").asString()).isEqualTo("2024-01-01");
        assertThat(JSON.readTree(response.body()).path("permitDate").asString()).isEqualTo("2027-12-01");
        assertThat(JSON.readTree(response.body()).path("serialNumber").asString()).isEqualTo("00000000001");
        assertThat(JSON.readTree(response.body()).path("name").asString()).isEqualTo("NGUYEN MINH AN");
        assertThat(JSON.readTree(response.body()).path("nationalityCode").asString()).isEqualTo("VN");
        assertThat(JSON.readTree(response.body()).path("visaCode").asString()).isEqualTo("D-2");
        assertThat(JSON.readTree(response.body()).path("registrationNumber").asString()).isEqualTo("000101-5000000");
        Object time=jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class);
        jdbc.update("update social_signup_registration set stay_expires_on='2026-08-31'");
        var refreshed=send("POST",DEMO,null,null,true);
        assertThat(refreshed.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(refreshed.body()).path("stayExpiresOn").asString()).isEqualTo("2027-12-31");
        assertThat(jdbc.queryForObject("select stay_expires_on from social_signup_registration",LocalDate.class)).isEqualTo(LocalDate.of(2027,12,31));
        assertThat(send("POST",DEMO,null,null,true).body()).isEqualTo(refreshed.body());
        assertThat(jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class)).isEqualTo(time);
        assertThat(jdbc.queryForObject("select expires_at from social_auth_session",Object.class)).isEqualTo(expires);
        assertThat(count("user_account")).isZero();
        verifyNoInteractions(ocr,apick,sms);
        jdbc.update("update social_auth_session set expires_at=current_timestamp-interval '1 minute'");
        assertError(send("POST",DEMO,null,null,true),401,"INVALID_SOCIAL_SESSION");
    }

    @Test void ordinaryGoogleSignupCanPrepareDemoWithoutResetPermission() throws Exception {
        demoSession(null);
        assertThat(JSON.readTree(send("GET",DEMO,null,null,true).body()).path("available").asBoolean()).isTrue();
        assertError(send("POST",DEMO,null,null,true),400,"REQUIRED_TERMS_NOT_AGREED");
        agree();
        var response=send("POST",DEMO,null,null,true);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).path("registrationNumber").asString()).isEqualTo("000101-5000000");
        assertThat(count("social_signup_registration")).isEqualTo(1);
        assertThat(count("temporary_onboarding_demo")).isZero();
        assertThat(count("user_account")).isZero();
        String payload=jdbc.queryForObject("select front_payload from social_signup_registration",String.class);
        String hash=jdbc.queryForObject("select token_hash from social_auth_session",String.class);
        assertThat(JSON.readTree(cipher.decrypt(payload,hash)).has("registrationNumber")).isFalse();
        verifyNoInteractions(ocr,apick,sms);
    }

    @Test void loginRequestsOfflineConsentOnlyOnDemoStartAndSwaggerDescribesContract() throws Exception {
        var start=send("GET","/api/auth/social/demo/google",null,null,true);
        assertThat(start.statusCode()).isEqualTo(302);
        var authorization=send("GET",start.headers().firstValue("Location").orElseThrow(),null,null,true);
        assertThat(authorization.statusCode()).isEqualTo(302);
        assertThat(URLDecoder.decode(URI.create(authorization.headers().firstValue("Location").orElseThrow()).getRawQuery(), java.nio.charset.StandardCharsets.UTF_8)).contains("access_type=offline", "prompt=consent select_account");
        var normal=send("GET","/api/auth/social/authorize/google?role=STUDENT",null,null,true);
        assertThat(normal.headers().firstValue("Location").orElseThrow()).contains("prompt=select_account").doesNotContain("access_type=offline", "consent");
        var doc=JSON.readTree(send("GET","/v3/api-docs",null,null,true).body());
        for (String side : List.of("front","back")) {
            assertThat(doc.path("paths").path("/api/auth/social/registration/"+side).path("post")
                    .path("description").asString()).contains("hirelink04@gmail.com", "시연");
        }
        assertThat(doc.path("paths").path(DEMO).path("post").path("responses").path("200")
                .path("content").path("application/json").path("schema").path("$ref").asString())
                .isEqualTo("#/components/schemas/TemporaryRegistrationDemoResponse");
        assertThat(doc.path("paths").path(DEMO).path("post").path("description").asString()).contains("2027-12-31");
        var properties=doc.path("components").path("schemas").path("TemporaryRegistrationDemoResponse").path("properties");
        assertThat(properties.path("issueDate").path("example").asString()).isEqualTo("2024-01-01");
        assertThat(properties.path("reportDate").path("example").asString()).isEqualTo("2024-01-01");
        assertThat(properties.path("permitDate").path("example").asString()).isEqualTo("2027-12-01");
        assertThat(properties.path("serialNumber").path("type").asString()).isEqualTo("string");
        assertThat(properties.path("name").path("example").asString()).isEqualTo("NGUYEN MINH AN");
        assertThat(properties.path("nationalityCode").path("example").asString()).isEqualTo("VN");
        assertThat(properties.path("visaCode").path("example").asString()).isEqualTo("D-2");
        assertThat(properties.path("registrationNumber").path("example").asString()).isEqualTo("000101-5000000");
        assertThat(doc.path("components").path("schemas").path("RegistrationVerificationResponse").path("properties").has("permitDate")).isTrue();
    }

    @Test void employerDemoRequestsOfflineConsentWithoutChangingNormalEmployerLogin() throws Exception {
        var start=send("GET","/api/auth/social/demo/employer/google",null,null,true);
        assertThat(start.statusCode()).isEqualTo(302);
        String location=start.headers().firstValue("Location").orElseThrow();
        assertThat(location).contains("role=EMPLOYER", "employerOnboardingDemo=true");
        var authorization=send("GET",location,null,null,true);
        assertThat(authorization.statusCode()).isEqualTo(302);
        assertThat(URLDecoder.decode(URI.create(authorization.headers().firstValue("Location").orElseThrow()).getRawQuery(), java.nio.charset.StandardCharsets.UTF_8)).contains("access_type=offline", "prompt=consent select_account");
        var normal=send("GET","/api/auth/social/authorize/google?role=EMPLOYER",null,null,true);
        assertThat(normal.headers().firstValue("Location").orElseThrow()).contains("prompt=select_account").doesNotContain("access_type=offline", "consent");
        var doc=JSON.readTree(send("GET","/v3/api-docs",null,null,true).body());
        assertThat(doc.path("paths").path("/api/auth/social/demo/employer/google").has("get")).isTrue();
    }

    @Test void phoneAndOnboardingStillRequiredAndResetAllowsFreshSignup() throws Exception {
        String access=createDemoAccount();
        var onboarding=send("POST","/api/students/me/onboarding",FULL_REQUEST,access,true);
        assertThat(onboarding.statusCode()).as(onboarding.body()).isEqualTo(200);
        long userId=jdbc.queryForObject("select id from user_account",Long.class);
        assertThat(jdbc.queryForObject("select name from user_account",String.class)).isEqualTo("NGUYEN MINH AN");
        assertThat(jdbc.queryForObject("select registered_at from student_registration_verification",Object.class)).isNotNull();
        assertThat(jdbc.queryForObject("select stay_expires_on from student_registration_verification",LocalDate.class)).isEqualTo(LocalDate.of(2027,12,31));
        jdbc.update("insert into student_enrollment_document(user_id,document_type,draft_id,draft_object_key) values(?,'ENROLLMENT',?,'demo/draft.pdf')",userId,UUID.randomUUID());
        jdbc.update("insert into user_account(role,email) values('STUDENT','unrelated@example.com')");
        var calls=new AtomicInteger();
        var reset=new TemporaryOnboardingDemoReset(source,identity -> {
            assertThat(cipher.decrypt(identity.encryptedRefreshToken(),"demo:GOOGLE:"+identity.subject())).isEqualTo("refresh-demo");
            calls.incrementAndGet();
        });
        assertThat(reset.run(false)).startsWith("CHECK OK");
        assertThat(count("user_account")).isEqualTo(2);
        assertThat(calls.get()).isZero();
        assertThat(reset.run(true)).startsWith("RESET COMPLETE");
        assertThat(calls.get()).isEqualTo(1);
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email from user_account",String.class)).isEqualTo("unrelated@example.com");
        for(String table:List.of("student_profile","student_registration_verification","student_enrollment_document",
                "student_career","student_preferred_work_time","refresh_token","auth_account","temporary_onboarding_demo")) {
            assertThat(count(table)).as(table).isZero();
        }
        assertThat(count("student_document_cleanup")).isEqualTo(1);
        assertThat(send("GET","/api/users/me/onboarding",null,access,true).statusCode()).isEqualTo(401);
        assertThat(reset.run(true)).contains("nothing changed");
        demoSession("new-refresh"); agree();
        assertThat(send("POST",DEMO,null,null,true).statusCode()).isEqualTo(200);
        verifyNoInteractions(ocr,apick);
    }

    @Test void unlinkFailureRollsBackAllDeletesAndCleanupReservations() throws Exception {
        createDemoAccount();
        var reset=new TemporaryOnboardingDemoReset(source,identity -> { throw new IllegalStateException("provider unavailable"); });
        long terms=count("user_term_agreement");
        assertThatThrownBy(() -> reset.run(true)).hasMessage("provider unavailable");
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(count("auth_account")).isEqualTo(1);
        assertThat(count("student_registration_verification")).isEqualTo(1);
        assertThat(count("user_term_agreement")).isEqualTo(terms);
        assertThat(count("temporary_onboarding_demo")).isEqualTo(1);
    }

    @Test void resetRefusesOtherRoleOrEmailBeforeUnlinkAndSupportsPreAccountReset() throws Exception {
        createDemoAccount();
        var calls=new AtomicInteger();
        var reset=new TemporaryOnboardingDemoReset(source,identity -> calls.incrementAndGet());
        jdbc.update("update user_account set email='someone-else@example.com'");
        assertThatThrownBy(() -> reset.run(true)).hasMessageContaining("Not the demo student");
        assertThat(calls.get()).isZero();
        assertThat(count("auth_account")).isEqualTo(1);
        jdbc.execute("truncate user_account,social_auth_session cascade");
        demoSession("pre-account-refresh"); agree();
        assertThat(reset.run(true)).startsWith("RESET COMPLETE");
        assertThat(count("social_auth_session")).isZero();
        assertThat(count("temporary_onboarding_demo")).isZero();
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void applicationsPreventResetWithoutAffectingEmployerOrGoogle() throws Exception {
        String access=createDemoAccount();
        assertThat(send("POST","/api/students/me/onboarding",FULL_REQUEST,access,true).statusCode()).isEqualTo(200);
        long student=jdbc.queryForObject("select id from user_account",Long.class);
        long employer=jdbc.queryForObject("insert into user_account(role,email) values('EMPLOYER','employer@example.com') returning id",Long.class);
        long workplace=jdbc.queryForObject("""
                insert into workplace(employer_user_id,workplace_name,business_registration_number,business_type_id,
                    workplace_address,latitude,longitude,employee_count_range)
                values(?,'test','1234567890',1,'address',37,127,'UNDER_5') returning id
                """,Long.class,employer);
        long job=jdbc.queryForObject("insert into job_posting(workplace_id,status) values(?,'DRAFT') returning id",Long.class,workplace);
        long batch=jdbc.queryForObject("insert into recommendation_batch(student_profile_id,algorithm_version,input_snapshot,created_at) values(?,'test','{}',now()) returning id",Long.class,student);
        long recommendation=jdbc.queryForObject("insert into recommendation(batch_id,job_posting_id,rank,score,created_at) values(?,?,1,80,now()) returning id",Long.class,batch,job);
        jdbc.update("""
                insert into application(recommendation_id,student_profile_id,job_posting_id,desired_start_date,
                    snapshot_version,application_snapshot,status,employer_response_deadline,applied_at)
                values(?,?,?,current_date,1,'{}','WAITING_RESPONSE',now()+interval '1 day',now())
                """,recommendation,student,job);
        var calls=new AtomicInteger();
        var reset=new TemporaryOnboardingDemoReset(source,identity -> calls.incrementAndGet());
        assertThatThrownBy(() -> reset.run(true)).hasMessageContaining("Applications exist");
        assertThat(calls.get()).isZero();
        assertThat(count("user_account")).isEqualTo(2);
        assertThat(count("application")).isEqualTo(1);
        assertThat(count("temporary_onboarding_demo")).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings={"image/png", "image/jpeg", "image/webp"})
    void normalUploadsReturnDemoAfterFileSelectionWithoutCallingProviders(String mime) throws Exception {
        demoSession(null); agree(); // Ordinary login: no dedicated demo endpoint or reset token.
        byte[] image=switch(mime) {
            case "image/jpeg" -> new byte[]{(byte)255,(byte)216,(byte)255,0};
            case "image/webp" -> "RIFF0000WEBPfixture".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            default -> new byte[]{(byte)137,80,78,71,13,10,26,10,0};
        };
        assertError(upload("back",image,mime,true),409,"REGISTRATION_FRONT_REQUIRED");
        var front=upload("front",image,mime,true);
        assertThat(front.statusCode()).as(front.body()).isEqualTo(200);
        assertThat(front.headers().firstValue("Cache-Control")).contains("no-store");
        var data=JSON.readTree(front.body());
        assertThat(data.path("name").asString()).isEqualTo("NGUYEN MINH AN");
        assertThat(data.path("nationalityCode").asString()).isEqualTo("VN");
        assertThat(data.path("visaCode").asString()).isEqualTo("D-2");
        assertThat(data.path("registrationNumber").asString()).isEqualTo("000101-5000000");
        assertThat(data.path("issueDate").asString()).isEqualTo("2024-01-01");
        assertThat(jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class)).isNull();
        var back=upload("back",image,mime,true);
        assertThat(back.statusCode()).as(back.body()).isEqualTo(200);
        var result=JSON.readTree(back.body());
        assertThat(result.path("serialNumber").asString()).isEqualTo("00000000001");
        assertThat(result.path("permitDate").asString()).isEqualTo("2027-12-01");
        assertThat(result.path("reportDate").asString()).isEqualTo("2024-01-01");
        assertThat(result.path("stayExpiresOn").asString()).isEqualTo("2027-12-31");
        assertThat(result.path("cardVerified").asBoolean()).isTrue();
        assertThat(result.path("requiresStayDocument").asBoolean()).isFalse();
        assertThat(result.path("stayDocumentVerified").asBoolean()).isFalse();
        assertThat(result.path("signupExpiresAt").asString()).isEqualTo(data.path("signupExpiresAt").asString());
        String payload=jdbc.queryForObject("select front_payload from social_signup_registration",String.class);
        String hash=jdbc.queryForObject("select token_hash from social_auth_session",String.class);
        assertThat(JSON.readTree(cipher.decrypt(payload,hash)).propertyNames())
                .containsExactlyInAnyOrder("name","nationalityCode","visaCode");
        assertThat(count("user_account")).isZero();
        assertThat(count("temporary_onboarding_demo")).isZero();
        assertError(upload("back",image,mime,true),409,"REGISTRATION_FRONT_REQUIRED");
        assertThat(upload("front",image,mime,true).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class)).isNull();
        verifyNoInteractions(ocr,apick,sms);
    }

    @Test void demoUploadsKeepConsentCsrfFileAndSessionChecks() throws Exception {
        byte[] png={(byte)137,80,78,71,13,10,26,10,0};
        assertError(upload("front",png,"image/png",true),401,"INVALID_SOCIAL_SESSION");
        demoSession(null);
        assertError(upload("front",png,"image/png",false),403,"INVALID_CSRF_TOKEN");
        assertError(upload("front",png,"image/png",true),400,"REQUIRED_TERMS_NOT_AGREED");
        agree();
        assertError(upload("front",new byte[0],"image/png",true),400,"INVALID_INPUT");
        assertError(upload("front",png,"image/jpeg",true),415,"UNSUPPORTED_FILE_TYPE");
        byte[] large=Arrays.copyOf(png,5*1024*1024+1);
        assertError(upload("front",large,"image/png",true),413,"FILE_TOO_LARGE");
        assertThat(count("social_signup_registration")).isZero();
        assertThat(upload("front",png,"image/png",true).statusCode()).isEqualTo(200);
        assertError(upload("back",png,"image/jpeg",true),415,"UNSUPPORTED_FILE_TYPE");
        assertError(upload("back",large,"image/png",true),413,"FILE_TOO_LARGE");
        assertThat(jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class)).isNull();
        jdbc.update("update social_auth_session set expires_at=current_timestamp-interval '1 minute'");
        assertError(upload("back",png,"image/png",true),401,"INVALID_SOCIAL_SESSION");
        assertThat(count("user_account")).isZero();
        verifyNoInteractions(ocr,apick,sms);
    }

    @ParameterizedTest
    @CsvSource({"GOOGLE,other@example.com", "KAKAO,hirelink04@gmail.com"})
    void nonDemoUploadsStillUseOcrAndApick(String provider,String email) throws Exception {
        session(AuthProvider.valueOf(provider),MemberRole.STUDENT,email,null); agree();
        when(ocr.recognize(any(byte[].class),eq("image/png"),eq(true)))
                .thenReturn(JSON.readTree("""
                        {"name":"OTHER STUDENT","nationality":"VN","visaCode":"D-2",
                        "registrationNumber":"0101015000000","issueDate":"2024-02-01"}
                        """));
        when(ocr.recognize(any(byte[].class),eq("image/png"),eq(false)))
                .thenReturn(JSON.readTree("""
                        {"serialNumber":"12345678901","stayExpiresOn":"2028-01-01"}
                        """));
        byte[] png={(byte)137,80,78,71,13,10,26,10,0};
        var front=upload("front",png,"image/png",true);
        assertThat(front.statusCode()).as(front.body()).isEqualTo(200);
        assertThat(JSON.readTree(front.body()).path("name").asString()).isEqualTo("OTHER STUDENT");
        var back=upload("back",png,"image/png",true);
        assertThat(back.statusCode()).as(back.body()).isEqualTo(200);
        assertThat(JSON.readTree(back.body()).path("stayExpiresOn").asString()).isEqualTo("2028-01-01");
        verify(ocr).recognize(any(byte[].class),eq("image/png"),eq(true));
        verify(ocr).recognize(any(byte[].class),eq("image/png"),eq(false));
        verify(apick).verify("0101015000000",LocalDate.of(2024,2,1),"12345678901");
    }

    @Test void employerCannotUseStudentDemoUploads() throws Exception {
        session(AuthProvider.GOOGLE,MemberRole.EMPLOYER,TemporaryOnboardingDemoRegistry.EMAIL,null);
        assertError(upload("front",new byte[]{(byte)137,80,78,71,13,10,26,10,0},"image/png",true),403,"FORBIDDEN");
        verifyNoInteractions(ocr,apick,sms);
    }

    @Test void demoUploadCanCompletePhoneSignupAndLegacyDemoCanBeRetaken() throws Exception {
        demoSession(null); agree();
        assertThat(send("POST",DEMO,null,null,true).statusCode()).isEqualTo(200);
        byte[] png={(byte)137,80,78,71,13,10,26,10,0};
        assertThat(upload("front",png,"image/png",true).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select card_verified_at from social_signup_registration",Object.class)).isNull();
        assertError(send("POST","/api/auth/social/phone-verifications",
                "{\"phoneNumber\":\"01000000000\"}",null,true),409,"REGISTRATION_VERIFICATION_REQUIRED");
        verifyNoInteractions(sms);
        assertThat(upload("back",png,"image/png",true).statusCode()).isEqualTo(200);
        completePhoneSignup();
        assertThat(count("user_account")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select stay_expires_on from student_registration_verification",LocalDate.class))
                .isEqualTo(LocalDate.of(2027,12,31));
        verifyNoInteractions(ocr,apick);
    }

    private HttpResponse<String> upload(String side,byte[] image,String mime,boolean withCsrf) throws Exception {
        String prefix="--boundary\r\nContent-Disposition: form-data; name=\"registrationFile\"; filename=\"sample\"\r\nContent-Type: "+mime+"\r\n\r\n";
        var body=HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(prefix),
                HttpRequest.BodyPublishers.ofByteArray(image),HttpRequest.BodyPublishers.ofString("\r\n--boundary--\r\n"));
        var request=HttpRequest.newBuilder(uri("/api/auth/social/registration/"+side))
                .header("Content-Type","multipart/form-data; boundary=boundary").POST(body);
        if(withCsrf) request.header("X-XSRF-TOKEN",csrf);
        return browser.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }

    private String createDemoAccount() throws Exception {
        demoSession("refresh-demo"); agree();
        assertThat(send("POST",DEMO,null,null,true).statusCode()).isEqualTo(200);
        return completePhoneSignup();
    }
    private String completePhoneSignup() throws Exception {
        String phone="{\"phoneNumber\":\"01000000000\"}";
        var request=send("POST","/api/auth/social/phone-verifications",phone,null,true);
        assertThat(request.statusCode()).as(request.body()).isEqualTo(200);
        var capture=ArgumentCaptor.forClass(SmsSendRequest.class);
        verify(sms,atLeastOnce()).sendAndWait(capture.capture());
        String message=capture.getValue().message();
        String code=message.substring("[HIRELINK] 인증번호 [".length(),message.length()-1);
        var result=send("POST","/api/auth/social/phone-verifications/verify",JSON.writeValueAsString(Map.of("phoneNumber","01000000000","code",code)),null,true);
        assertThat(result.statusCode()).as(result.body()).isEqualTo(201);
        return JSON.readTree(result.body()).path("accessToken").asString();
    }
    private void demoSession(String refresh) { session(AuthProvider.GOOGLE,MemberRole.STUDENT,TemporaryOnboardingDemoRegistry.EMAIL,refresh); }
    private void session(AuthProvider provider,MemberRole role,String email,String refresh) {
        String token=auth.createSession(provider,"demo-subject",role,email,refresh);
        cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("socialSignup")).toList()
                .forEach(c -> cookies.getCookieStore().remove(uri("/"),c));
        var cookie=new HttpCookie("socialSignup",token);cookie.setPath("/api/auth");cookie.setVersion(0);
        cookies.getCookieStore().add(uri("/"),cookie);
    }
    private void agree() throws Exception {
        var values=jdbc.queryForList("select id from term_type where is_social_signup and is_required",Long.class).stream()
                .map(id -> Map.of("termTypeId",id,"version","v1","isAgreed",true)).toList();
        assertThat(send("PUT","/api/auth/social/terms",JSON.writeValueAsString(Map.of("agreements",values)),null,true).statusCode()).isEqualTo(200);
    }
    private URI uri(String path) { return URI.create("http://localhost:"+port+path); }
    private HttpResponse<String> send(String method,String path,String body,String access,boolean withCsrf) throws Exception {
        var request=HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json")
                .method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
        if(withCsrf && csrf!=null) request.header("X-XSRF-TOKEN",csrf);
        if(access!=null) request.header("Authorization","Bearer "+access);
        return browser.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    private long count(String table) { return jdbc.queryForObject("select count(*) from "+table,Long.class); }
    private void assertError(HttpResponse<String> response,int status,String code) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo(code);
    }
}
