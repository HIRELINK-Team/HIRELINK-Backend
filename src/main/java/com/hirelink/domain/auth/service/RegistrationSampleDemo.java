package com.hirelink.domain.auth.service;

import static com.hirelink.domain.auth.service.RegistrationDocumentSupport.*;

import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.hirelink.global.exception.SocialAuthException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Temporary presentation mode identified by the sample's OCR values. */
@Component
public class RegistrationSampleDemo {

	static final String PAYLOAD_KEY = "registrationSampleSet";
	private static final String SAMPLE_SET = "ocr-sample-v1";
	private final boolean enabled;

	public RegistrationSampleDemo(
			@Value("${registration-verification.sample-demo.enabled:false}") boolean enabled) {
		this.enabled = enabled;
	}

	public boolean matchesFront(JsonNode result) {
		return enabled
				&& "REPUBLIC OF UTOPIA".equalsIgnoreCase(text(result, "nationality"))
				&& "D-8".equals(text(result, "visaCode"))
				&& "1234561234567".equals(text(result, "registrationNumber"));
	}

	// Called only after the sample OCR values match. Missing OCR fields still fail.
	JsonNode correctFront(JsonNode result) {
		text(result, "name");
		date(result, "issueDate");
		String nationality = text(result, "nationality");
		String visa = text(result, "visaCode");
		String number = text(result, "registrationNumber");
		ObjectNode corrected = ((ObjectNode) result).deepCopy();
		if ("REPUBLIC OF UTOPIA".equalsIgnoreCase(nationality)) { corrected.put("nationality", "VN"); }
		if ("D-8".equals(visa)) { corrected.put("visaCode", "D-2"); }
		if ("1234561234567".equals(number)) { corrected.put("registrationNumber", "0001015000000"); }
		return corrected;
	}

	JsonNode correctBack(JsonNode result) {
		LocalDate expiry = date(result, "stayExpiresOn");
		ObjectNode corrected = ((ObjectNode) result).deepCopy();
		if (expiry.isBefore(LocalDate.now(ZoneId.of("Asia/Seoul")))) {
			corrected.put("stayExpiresOn", "2027-12-31");
		}
		return corrected;
	}

	String sampleSet() { return SAMPLE_SET; }

	void requireActive(String sampleSet) {
		if (!enabled || !sampleSet().equals(sampleSet)) {
			throw new SocialAuthException(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRATION_SAMPLE_DEMO_UNAVAILABLE",
					"샘플 시연이 종료되었거나 설정이 변경되었습니다. 등록증 앞면부터 다시 진행해주세요.");
		}
	}

	void requireBack(String sampleSet, JsonNode result) {
		requireActive(sampleSet);
		if (!"10231111111".equals(text(result, "serialNumber"))) {
			throw new SocialAuthException(HttpStatus.UNPROCESSABLE_ENTITY, "REGISTRATION_SAMPLE_MISMATCH",
					"시연용 등록증 뒷면의 일련번호가 일치하지 않습니다. 샘플 뒷면을 다시 촬영하거나 업로드해주세요.");
		}
	}
}
