package com.hirelink.domain.student.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.hirelink.domain.student.entity.StudentRegistrationVerification;
import com.hirelink.domain.student.repository.StudentRegistrationVerificationRepository;
import com.hirelink.global.exception.D10HiringAccessRestrictedException;
import com.hirelink.global.exception.VisaExpiryAccessRestrictedException;

class StudentVisaAccessPolicyTest {

	private static final long STUDENT_ID = 1L;
	private final StudentRegistrationVerificationRepository registrations =
			mock(StudentRegistrationVerificationRepository.class);

	@Test
	void allowsExpiryDayGracePeriodAndLastGraceDay() {
		assertAllowed(LocalDate.of(2026, 12, 1), "2026-12-01T14:59:59Z");
		assertAllowed(LocalDate.of(2026, 12, 1), "2026-12-01T15:00:00Z");
		assertAllowed(LocalDate.of(2026, 12, 1), "2026-12-30T15:00:00Z");
	}

	@Test
	void restrictsAtKoreaMidnightAfterThirtyGraceDays() {
		StudentVisaAccessPolicy beforeBoundary = policy(LocalDate.of(2026, 12, 1), "2026-12-31T14:59:59Z");
		StudentVisaAccessPolicy atBoundary = policy(LocalDate.of(2026, 12, 1), "2026-12-31T15:00:00Z");

		assertThat(beforeBoundary.isHiringAccessRestricted(STUDENT_ID)).isFalse();
		assertThat(atBoundary.isHiringAccessRestricted(STUDENT_ID)).isTrue();
		assertThatThrownBy(() -> atBoundary.requireHiringAccess(STUDENT_ID))
				.isInstanceOf(VisaExpiryAccessRestrictedException.class);
	}

	@Test
	void doesNotAddRestrictionToStudentWithoutFinalRegistration() {
		when(registrations.findById(STUDENT_ID)).thenReturn(Optional.empty());
		var policy = new StudentVisaAccessPolicy(registrations,
				Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC));

		assertThatCode(() -> policy.requireHiringAccess(STUDENT_ID)).doesNotThrowAnyException();
	}

	@Test
	void restrictsOnlyFinalD10WithDistinctReason() {
		StudentRegistrationVerification registration = mock(StudentRegistrationVerification.class);
		when(registration.getVisaCode()).thenReturn("D-10");
		when(registration.getStayExpiresOn()).thenReturn(LocalDate.of(2027, 12, 31));
		when(registrations.findById(STUDENT_ID)).thenReturn(Optional.of(registration));
		var policy = new StudentVisaAccessPolicy(registrations,
				Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneOffset.UTC));

		assertThat(policy.hiringAccessRestriction(STUDENT_ID))
				.isEqualTo(StudentVisaAccessPolicy.HiringAccessRestriction.D10);
		assertThatThrownBy(() -> policy.requireHiringAccess(STUDENT_ID))
				.isInstanceOf(D10HiringAccessRestrictedException.class);
	}

	@Test
	void doesNotExpandD10RestrictionToOtherFinalVisaCodes() {
		StudentRegistrationVerification registration = mock(StudentRegistrationVerification.class);
		when(registration.getVisaCode()).thenReturn("F-2");
		when(registration.getStayExpiresOn()).thenReturn(LocalDate.of(2027, 12, 31));
		when(registrations.findById(STUDENT_ID)).thenReturn(Optional.of(registration));
		var policy = new StudentVisaAccessPolicy(registrations,
				Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneOffset.UTC));

		assertThatCode(() -> policy.requireHiringAccess(STUDENT_ID)).doesNotThrowAnyException();
	}

	private void assertAllowed(LocalDate expiry, String instant) {
		assertThat(policy(expiry, instant).isHiringAccessRestricted(STUDENT_ID)).isFalse();
	}

	private StudentVisaAccessPolicy policy(LocalDate expiry, String instant) {
		StudentRegistrationVerification registration = mock(StudentRegistrationVerification.class);
		when(registration.getVisaCode()).thenReturn("D-2");
		when(registration.getStayExpiresOn()).thenReturn(expiry);
		when(registrations.findById(STUDENT_ID)).thenReturn(Optional.of(registration));
		return new StudentVisaAccessPolicy(registrations,
				Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
	}
}
