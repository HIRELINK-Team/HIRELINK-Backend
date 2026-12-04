package com.hirelink.domain.auth.service;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PhoneVerificationRateLimitPolicyTest {

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
			.withUserConfiguration(PhoneVerificationRateLimitPolicy.class);

	@Test
	void enabledByDefault() {
		contextRunner.run(context -> assertThat(context.getBean(PhoneVerificationRateLimitPolicy.class).isEnabled())
				.isTrue());
	}

	@Test
	void canBeDisabledByConfiguration() {
		contextRunner.withPropertyValues("sms.verification-rate-limit.enabled=false")
				.run(context -> assertThat(context.getBean(PhoneVerificationRateLimitPolicy.class).isEnabled())
						.isFalse());
	}
}
