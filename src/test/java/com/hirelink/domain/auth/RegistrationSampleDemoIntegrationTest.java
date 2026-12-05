package com.hirelink.domain.auth;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import com.hirelink.domain.auth.service.RegistrationSampleDemo;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.ArgumentCaptor;

import com.hirelink.domain.auth.client.ApickRegistrationClient;
import com.hirelink.domain.auth.client.RegistrationOcrClient;
import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.auth.service.RegistrationCipher;
import com.hirelink.domain.auth.service.SocialAuthService;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.global.sms.SmsSender;
import com.hirelink.global.sms.SmsSendRequest;
import com.hirelink.support.PostgreSQLIntegrationTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RegistrationSampleDemoIntegrationTest extends PostgreSQLIntegrationTest {

	private static final String PATH = "/api/auth/social/registration/";
	private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 0};
	private static final byte[] BACK = {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 1};
	private static final String NUMBER = "0001015000000";
	private static final String DISPLAY_NUMBER = "000101-5000000";
	private static final String SERIAL = "00000000001";
	private static final ObjectMapper JSON = new ObjectMapper();
	@LocalServerPort int port;
	@Autowired JdbcTemplate jdbc;
	@Autowired SocialAuthService auth;
	@Autowired RegistrationCipher cipher;
	@MockitoBean RegistrationOcrClient ocr;
	@MockitoBean ApickRegistrationClient apick;
	@MockitoBean SmsSender smsSender;
	@Autowired RegistrationSampleDemo sampleDemo;


	@Autowired UserAccountRepository users;
	private CookieManager cookies;
	private HttpClient browser;
	private String csrf;
	private String token;
	private LocalDate today;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("jwt.secret", () -> Base64.getEncoder().encodeToString(new byte[32]));
		registry.add("auth.cookie.secure", () -> false);
		registry.add("auth.social.enabled", () -> true);
		registry.add("auth.social.callback-base-url", () -> "http://localhost");
		registry.add("auth.social.frontend-redirect-uri", () -> "http://localhost/social/callback");
		registry.add("registration-verification.enabled", () -> true);
		registry.add("registration-verification.sample-demo.enabled", () -> true);
		registry.add("registration-verification.encryption-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
		for (String provider : new String[]{"google", "kakao"}) {
			registry.add("auth.social." + provider + ".client-id", () -> "test-client");
			registry.add("auth.social." + provider + ".client-secret", () -> "test-secret");
		}
	}

	@AfterEach
	void resetTermVersions() {
		jdbc.update("update term_type set current_version='v1'");
		ReflectionTestUtils.setField(sampleDemo, "enabled", true);
	}

	@BeforeEach
	void setup() throws Exception {
		jdbc.update("update term_type set current_version='v1'");
		jdbc.execute("TRUNCATE TABLE user_account, social_auth_session RESTART IDENTITY CASCADE");
		cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
		browser = HttpClient.newBuilder().cookieHandler(cookies).build();
		setSession(AuthProvider.GOOGLE, MemberRole.STUDENT, "presenter");
		csrf = JSON.readTree(get("/api/auth/csrf").body()).path("token").asString();
		today = LocalDate.now(ZoneId.of("Asia/Seoul"));
		sampleOcr();
	}

    @ParameterizedTest
    @EnumSource(value = AuthProvider.class, names = {"GOOGLE", "KAKAO"})
    void arbitrarySocialPresentersMustUploadBothSamplesAndVerifyPhone(AuthProvider provider) throws Exception {
        setSession(provider, MemberRole.STUDENT, "presenter-" + provider);
        sampleOcr();
        agree();
        HttpResponse<String> front = upload("front", PNG);
        assertThat(front.statusCode()).as(front.body()).isEqualTo(200);
        JsonNode result = JSON.readTree(front.body());
        assertThat(result.path("name").asString()).isEqualTo("HONG SAMPLE");
        assertThat(result.path("nationalityCode").asString()).isEqualTo("VN");
        assertThat(result.path("visaCode").asString()).isEqualTo("D-2");
        assertThat(result.path("registrationNumber").asString()).isEqualTo(DISPLAY_NUMBER);
        assertThat(result.path("issueDate").asString()).isEqualTo("2023-04-01");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        HttpResponse<String> back = upload("back", BACK);
        assertThat(back.statusCode()).as(back.body()).isEqualTo(200);
        JsonNode verified = JSON.readTree(back.body());
        assertThat(verified.path("serialNumber").asString()).isEqualTo("10231111111");
        assertThat(verified.path("permitDate").asString()).isEqualTo("2023-04-01");
        assertThat(verified.path("reportDate").asString()).isEqualTo("2023-04-01");
        assertThat(verified.path("stayExpiresOn").asString()).isEqualTo("2027-12-31");
        assertThat(verified.path("cardVerified").asBoolean()).isTrue();
        assertThat(verified.path("requiresStayDocument").asBoolean()).isFalse();
        String code = sendPhoneCode();
        assertThat(users.count()).isZero();
        HttpResponse<String> confirmed = phoneConfirm(code);
        assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(201);
        assertThat(users.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select name from user_account", String.class)).isEqualTo("HONG SAMPLE");
        assertThat(jdbc.queryForObject("select count(*) from student_registration_verification", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from student_profile", Long.class)).isZero();
        verify(ocr).recognize(any(), anyString(), eq(true));
        verify(ocr).recognize(any(), anyString(), eq(false));
        verifyNoInteractions(apick);
    }

    @Test
    void mismatchedBackOcrDoesNotVerifyAndCanBeRetried() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        when(ocr.recognize(any(), anyString(), eq(false))).thenAnswer(invocation -> backResult(today, SERIAL));
        assertError(upload("back", BACK), 422, "REGISTRATION_SAMPLE_MISMATCH");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        sampleOcr();
        assertThat(upload("back", BACK).statusCode()).isEqualTo(200);
        verify(ocr).recognize(any(), anyString(), eq(true));
        verify(ocr, times(2)).recognize(any(), anyString(), eq(false));
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void sampleDoesNotSkipTermsOrCsrfOrSessionOwnership() throws Exception {
        assertError(upload("front", PNG), 400, "REQUIRED_TERMS_NOT_AGREED");
        agree();
        assertThat(send(uploadRequest("front", PNG, "image/png", null, "", false)).statusCode()).isEqualTo(403);
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        setSession(AuthProvider.KAKAO, MemberRole.STUDENT, "other");
        agree();
        assertError(upload("back", BACK), 409, "REGISTRATION_FRONT_REQUIRED");
        setSession(AuthProvider.GOOGLE, MemberRole.EMPLOYER, "employer");
        assertThat(upload("front", PNG).statusCode()).isEqualTo(403);
        verify(ocr).recognize(any(), anyString(), eq(true));
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void nonmatchingFrontAndSampleBackUseRealOcrAndApick() throws Exception {
        when(ocr.recognize(any(), anyString(), eq(true))).thenAnswer(invocation -> frontResult());
        agree();
        assertThat(upload("front", BACK).statusCode()).isEqualTo(200);
        assertThat(upload("back", BACK).statusCode()).isEqualTo(200);
        verify(ocr).recognize(any(), anyString(), eq(true));
        verify(ocr).recognize(any(), anyString(), eq(false));
        verify(apick).verify(NUMBER, LocalDate.of(2020, 1, 1), "10231111111");
    }

    @Test
    void ordinaryFrontReuploadRemovesPreviousSampleEligibility() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        ordinaryOcr();
        assertThat(upload("front", BACK).statusCode()).isEqualTo(200);
        assertThat(upload("back", BACK).statusCode()).isEqualTo(200);
        verify(apick).verify(NUMBER, LocalDate.of(2020, 1, 1), SERIAL);
    }

    @Test
    void disabledModeKeepsOrdinaryVerification() throws Exception {
        ReflectionTestUtils.setField(sampleDemo, "enabled", false);
        ordinaryOcr();
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        assertThat(upload("back", BACK).statusCode()).isEqualTo(200);
        verify(apick).verify(NUMBER, LocalDate.of(2020, 1, 1), SERIAL);
    }

    @Test
    void disablingModeBeforeBackRejectsPendingSample() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        ReflectionTestUtils.setField(sampleDemo, "enabled", false);
        assertError(upload("back", BACK), 503, "REGISTRATION_SAMPLE_DEMO_UNAVAILABLE");
        verify(ocr).recognize(any(), anyString(), eq(true));
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void disablingModeBeforePhoneConfirmationCannotCreateAccount() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        assertThat(upload("back", BACK).statusCode()).isEqualTo(200);
        String code = sendPhoneCode();
        ReflectionTestUtils.setField(sampleDemo, "enabled", false);
        assertError(phoneRequest(), 503, "REGISTRATION_SAMPLE_DEMO_UNAVAILABLE");
        assertError(phoneConfirm(code), 503, "REGISTRATION_SAMPLE_DEMO_UNAVAILABLE");
        assertThat(users.count()).isZero();
    }

    @Test
    void swaggerDescribesSampleModeAndFailures() throws Exception {
        JsonNode paths = JSON.readTree(get("/v3/api-docs").body()).path("paths");
        JsonNode front = paths.path(PATH + "front").path("post");
        assertThat(front.path("description").asString()).contains("REGISTRATION_SAMPLE_DEMO_ENABLED", "OCR 추출값", "Google", "Kakao")
            .doesNotContain("SHA-256");
        JsonNode back = paths.path(PATH + "back").path("post");
        assertThat(back.path("responses").path("422").toString()).contains("REGISTRATION_SAMPLE_MISMATCH");
        assertThat(back.path("responses").path("503").toString()).contains("REGISTRATION_SAMPLE_DEMO_UNAVAILABLE");
        assertThat(paths.path("/api/auth/social/phone-verifications/verify").path("post").path("responses").path("503").toString())
            .contains("REGISTRATION_SAMPLE_DEMO_UNAVAILABLE");
    }

    @Test
    void sampleOcrFailureDoesNotFallBackToFixtureOrVerifyAccount() throws Exception {
        agree();
        when(ocr.recognize(any(), anyString(), eq(true))).thenThrow(
            new com.hirelink.global.exception.SocialAuthException(org.springframework.http.HttpStatus.BAD_GATEWAY,
                "REGISTRATION_OCR_FAILED", "등록증 인식 서비스를 이용할 수 없습니다."));
        assertError(upload("front", PNG), 502, "REGISTRATION_OCR_FAILED");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        assertThat(users.count()).isZero();
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void sampleMissingFieldsAreNotInvented() throws Exception {
        agree();
        when(ocr.recognize(any(), anyString(), eq(true))).thenReturn(JSON.createObjectNode());
        assertError(upload("front", PNG), 422, "UNREADABLE_REGISTRATION");
        assertThat(users.count()).isZero();
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void samplePreservesValidOcrValuesAndOptionalMissingDates() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        when(ocr.recognize(any(), anyString(), eq(false))).thenAnswer(invocation -> backResult(today, "10231111111"));
        HttpResponse<String> back = upload("back", BACK);
        assertThat(back.statusCode()).as(back.body()).isEqualTo(200);
        JsonNode result = JSON.readTree(back.body());
        assertThat(result.path("stayExpiresOn").asString()).isEqualTo(today.toString());
        assertThat(result.path("permitDate").isNull()).isTrue();
        assertThat(result.path("reportDate").isNull()).isTrue();
        verifyNoInteractions(apick);
    }

    @Test
    void differentImageBytesWithMatchingOcrStillQualify() throws Exception {
        agree();
        assertThat(upload("front", BACK).statusCode()).isEqualTo(200);
        assertThat(upload("back", PNG).statusCode()).isEqualTo(200);
        verify(ocr).recognize(any(), anyString(), eq(true));
        verify(ocr).recognize(any(), anyString(), eq(false));
        verifyNoInteractions(apick);
    }

    @Test
    void disabledModeDoesNotCorrectSampleOcr() throws Exception {
        ReflectionTestUtils.setField(sampleDemo, "enabled", false);
        agree();
        assertError(upload("front", PNG), 422, "UNREADABLE_REGISTRATION");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        verify(ocr).recognize(any(), anyString(), eq(true));
        verifyNoInteractions(apick, smsSender);
    }

    @ParameterizedTest
    @ValueSource(strings = {"serialNumber", "stayExpiresOn"})
    void missingBackFieldsCannotVerifySample(String missingField) throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        var result = JSON.createObjectNode().put("serialNumber", "10231111111")
            .put("stayExpiresOn", "2025-04-01");
        result.remove(missingField);
        when(ocr.recognize(any(), anyString(), eq(false))).thenReturn(result);
        assertError(upload("back", BACK), 422, "UNREADABLE_REGISTRATION");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        verifyNoInteractions(apick, smsSender);
    }

    @Test
    void backOcrFailureCannotVerifySample() throws Exception {
        agree();
        assertThat(upload("front", PNG).statusCode()).isEqualTo(200);
        when(ocr.recognize(any(), anyString(), eq(false))).thenThrow(
            new com.hirelink.global.exception.SocialAuthException(org.springframework.http.HttpStatus.BAD_GATEWAY,
                "REGISTRATION_OCR_FAILED", "등록증 인식 서비스를 이용할 수 없습니다."));
        assertError(upload("back", BACK), 502, "REGISTRATION_OCR_FAILED");
        assertError(phoneRequest(), 409, "REGISTRATION_VERIFICATION_REQUIRED");
        verifyNoInteractions(apick, smsSender);
    }

    private void sampleOcr() {
        when(ocr.recognize(any(), anyString(), eq(true))).thenAnswer(invocation -> JSON.readTree("""
            {"name":"HONG SAMPLE","nationality":"REPUBLIC OF UTOPIA","visaCode":"D-8",
             "registrationNumber":"1234561234567","issueDate":"2023-04-01"}
            """));
        when(ocr.recognize(any(), anyString(), eq(false))).thenAnswer(invocation -> JSON.readTree("""
            {"serialNumber":"10231111111","stayExpiresOn":"2025-04-01",
             "permitDate":"2023-04-01","reportDate":"2023-04-01"}
            """));
    }

    private void ordinaryOcr() {
        when(ocr.recognize(any(), anyString(), eq(true))).thenAnswer(invocation -> frontResult());
        when(ocr.recognize(any(), anyString(), eq(false))).thenAnswer(invocation -> backResult(today, SERIAL));
    }

    private void setSession(AuthProvider provider, MemberRole role, String subject) {
        token = auth.createSession(provider, subject, role, "presenter@example.invalid");
        cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("socialSignup"))
            .toList().forEach(c -> cookies.getCookieStore().remove(uri("/"), c));
        HttpCookie cookie = new HttpCookie("socialSignup", token);
        cookie.setPath("/api/auth");
        cookie.setVersion(0);
        cookies.getCookieStore().add(uri("/"), cookie);
    }

    private HttpResponse<String> upload(String side, byte[] image) throws Exception {
        return send(uploadRequest(side, image, "image/png", csrf, "", false));
    }
	private JsonNode frontResult() {
		return JSON.readTree("{\"name\":\"TEST STUDENT\",\"nationality\":\"VIETNAM\",\"visaCode\":\"D-2\",\"registrationNumber\":\"" + NUMBER + "\",\"issueDate\":\"2020-01-01\"}");
	}
	private JsonNode backResult(LocalDate date, String serial) {
		return JSON.createObjectNode().put("stayExpiresOn", date.toString()).put("serialNumber", serial);
	}
	private void agree() throws Exception {
		List<Map<String, Object>> values = jdbc.queryForList("select id from term_type where is_social_signup and is_required", Long.class)
				.stream().map(id -> Map.<String, Object>of("termTypeId", id, "version", "v1", "isAgreed", true)).toList();
		HttpResponse<String> response = saveTerms(values);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
	}
	private HttpResponse<String> saveTerms(List<Map<String, Object>> values) throws Exception {
		return send(HttpRequest.newBuilder(uri("/api/auth/social/terms")).header("Content-Type", "application/json")
				.header("X-XSRF-TOKEN", csrf).PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("agreements", values)))).build());
	}
	private HttpRequest uploadRequest(String side, byte[] image, String kind, String csrfValue, String extra, boolean duplicate) {
		String part = side.equals("stay-document") ? "stayDocument" : "registrationFile";
		String header = "--boundary\r\nContent-Disposition: form-data; name=\"" + part + "\"; filename=\"capture\"\r\nContent-Type: " + kind + "\r\n\r\n";
		byte[] prefix = header.getBytes(StandardCharsets.UTF_8);
		byte[] suffix = ("\r\n" + extra + "--boundary--\r\n").getBytes(StandardCharsets.UTF_8);
		var body = duplicate ? HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(prefix),
				HttpRequest.BodyPublishers.ofByteArray(image), HttpRequest.BodyPublishers.ofString("\r\n" + header),
				HttpRequest.BodyPublishers.ofByteArray(image), HttpRequest.BodyPublishers.ofByteArray(suffix))
				: HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(prefix), HttpRequest.BodyPublishers.ofByteArray(image), HttpRequest.BodyPublishers.ofByteArray(suffix));
		HttpRequest.Builder request = HttpRequest.newBuilder(uri(PATH + side)).header("Content-Type", "multipart/form-data; boundary=boundary")
				.header("Authorization", "Bearer ignored-for-cookie-auth").POST(body);
		if (csrfValue != null) { request.header("X-XSRF-TOKEN", csrfValue); }
		return request.build();
	}
	private URI uri(String path) { return URI.create("http://localhost:" + port + path); }
	private HttpResponse<String> get(String path) throws Exception { return send(HttpRequest.newBuilder(uri(path)).GET().build()); }
	private HttpResponse<String> send(HttpRequest request) throws Exception { return browser.send(request, HttpResponse.BodyHandlers.ofString()); }
	private void assertError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(JSON.readTree(response.body()).path("code").asString()).isEqualTo(code);
		assertThat(response.body()).doesNotContain(NUMBER, DISPLAY_NUMBER, SERIAL);
	}
	private HttpRequest phoneHttpRequest(String suffix, Map<String, String> value) {
		return HttpRequest.newBuilder(uri("/api/auth/social/phone-verifications" + suffix))
				.header("Content-Type", "application/json").header("X-XSRF-TOKEN", csrf)
				.header("Authorization", "Bearer ignored-for-cookie-auth")
				.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(value))).build();
	}
	private HttpResponse<String> phoneRequest() throws Exception {
		return send(phoneHttpRequest("", Map.of("phoneNumber", "01000000000")));
	}
	private HttpResponse<String> phoneConfirm(String code) throws Exception {
		return send(phoneHttpRequest("/verify", Map.of("phoneNumber", "01000000000", "code", code)));
	}
	private String sendPhoneCode() throws Exception {
		HttpResponse<String> response = phoneRequest();
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		ArgumentCaptor<SmsSendRequest> sent = ArgumentCaptor.forClass(SmsSendRequest.class);
		verify(smsSender, atLeastOnce()).sendAndWait(sent.capture());
		String message = sent.getValue().message();
		return message.substring("[HIRELINK] 인증번호 [".length(), message.length() - 1);
	}
}
