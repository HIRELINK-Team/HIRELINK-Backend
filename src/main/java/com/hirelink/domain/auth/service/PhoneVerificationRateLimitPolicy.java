package com.hirelink.domain.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PhoneVerificationRateLimitPolicy {

	private final boolean enabled;

	public PhoneVerificationRateLimitPolicy(
			@Value("${sms.verification-rate-limit.enabled:true}") boolean enabled) {
		this.enabled = enabled;
	}

	public boolean isEnabled() {
		return enabled;
	}
}
