package com.hirelink.domain.student.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import org.springframework.stereotype.Component;

import com.hirelink.domain.student.repository.StudentRegistrationVerificationRepository;
import com.hirelink.global.exception.NonD2HiringAccessRestrictedException;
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
		HiringAccessRestriction restriction = hiringAccessRestriction(studentId);
		if (restriction == HiringAccessRestriction.NON_D2) {
			throw new NonD2HiringAccessRestrictedException();
		}
		if (restriction == HiringAccessRestriction.VISA_EXPIRY) {
			throw new VisaExpiryAccessRestrictedException();
		}
	}

	public boolean isHiringAccessRestricted(Long studentId) {
		return hiringAccessRestriction(studentId) != HiringAccessRestriction.NONE;
	}

	public HiringAccessRestriction hiringAccessRestriction(Long studentId) {
		var registration = registrations.findById(studentId).orElse(null);
		if (registration == null) {
			return HiringAccessRestriction.NONE;
		}
		if (!"D-2".equals(registration.getVisaCode())) {
			return HiringAccessRestriction.NON_D2;
		}
		LocalDate expiry = registration.getStayExpiresOn();
		LocalDate today = LocalDate.now(clock.withZone(KOREA_ZONE));
		return today.isAfter(expiry.plusDays(GRACE_PERIOD_DAYS))
				? HiringAccessRestriction.VISA_EXPIRY
				: HiringAccessRestriction.NONE;
	}

	public enum HiringAccessRestriction {
		NONE,
		NON_D2,
		VISA_EXPIRY
	}
}
