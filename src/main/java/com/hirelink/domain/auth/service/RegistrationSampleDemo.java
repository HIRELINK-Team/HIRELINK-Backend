package com.hirelink.domain.auth.service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.hirelink.global.exception.SocialAuthException;

/** Temporary presentation mode. Only exact, server-configured sample bytes qualify. */
@Component
public class RegistrationSampleDemo {

	static final String PAYLOAD_KEY = "registrationSampleSet";
	private final boolean enabled;
	private final String frontHash;
	private final String backHash;

	public RegistrationSampleDemo(
			@Value("${registration-verification.sample-demo.enabled:false}") boolean enabled,
			@Value("${registration-verification.sample-demo.front-sha256:}") String frontHash,
			@Value("${registration-verification.sample-demo.back-sha256:}") String backHash) {
		this.enabled = enabled;
		this.frontHash = frontHash.trim().toLowerCase(java.util.Locale.ROOT);
		this.backHash = backHash.trim().toLowerCase(java.util.Locale.ROOT);
		if (enabled && (!this.frontHash.matches("[0-9a-f]{64}")
				|| !this.backHash.matches("[0-9a-f]{64}") || this.frontHash.equals(this.backHash))) {
			throw new IllegalArgumentException("Sample demo requires distinct front/back SHA-256 hashes");
		}
	}

	public boolean matchesFront(byte[] bytes) {
		return enabled && frontHash.equals(sha256(bytes));
	}

	String sampleSet() { return frontHash + ":" + backHash; }

	void requireActive(String sampleSet) {
		if (!enabled || !sampleSet().equals(sampleSet)) {
			throw new SocialAuthException(HttpStatus.SERVICE_UNAVAILABLE, "REGISTRATION_SAMPLE_DEMO_UNAVAILABLE",
					"샘플 시연이 종료되었거나 설정이 변경되었습니다. 등록증 앞면부터 다시 진행해주세요.");
		}
	}

	void requireBack(String sampleSet, byte[] bytes) {
		requireActive(sampleSet);
		if (!backHash.equals(sha256(bytes))) {
			throw new SocialAuthException(HttpStatus.UNPROCESSABLE_ENTITY, "REGISTRATION_SAMPLE_MISMATCH",
					"지정된 시연용 뒷면 원본 파일을 업로드해주세요. 일반 등록증은 앞면부터 다시 진행해주세요.");
		}
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}
}
