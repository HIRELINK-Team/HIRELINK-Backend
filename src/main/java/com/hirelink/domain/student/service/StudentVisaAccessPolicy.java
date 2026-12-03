package com.hirelink.domain.student.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.stereotype.Component;

import com.hirelink.domain.student.repository.StudentRegistrationVerificationRepository;
import com.hirelink.global.exception.VisaExpiryAccessRestrictedException;

@Component
public class StudentVisaAccessPolicy {

	private static final ZoneId KOREA_ZONE = ZoneId.of("Asia/Seoul");
	private static final long GRACE_PERIOD_DAYS = 30;

	private final StudentRegistrationVerificationRepository registrations;
	private final Clock clock;

	public StudentVisaAccessPolicy(StudentRegistrationVerificationRepository registrations, Clock clock) {
		this.registrations = registrations;
		this.clock = clock;
	}

	public void requireHiringAccess(Long studentId) {
		if (isHiringAccessRestricted(studentId)) {
			throw new VisaExpiryAccessRestrictedException();
		}
	}

	public boolean isHiringAccessRestricted(Long studentId) {
		LocalDate expiry = registrations.findById(studentId)
				.map(registration -> registration.getStayExpiresOn())
				.orElse(null);
		if (expiry == null) {
			return false;
		}
		LocalDate today = LocalDate.now(clock.withZone(KOREA_ZONE));
		return today.isAfter(expiry.plusDays(GRACE_PERIOD_DAYS));
	}
}
