package com.hirelink.domain.student.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.student.entity.StudentEnrollmentDocument;
import com.hirelink.domain.student.entity.StudentProfile;
import com.hirelink.domain.student.entity.StudentRegistrationVerification;
import com.hirelink.domain.student.repository.StudentEnrollmentDocumentRepository;
import com.hirelink.domain.student.repository.StudentProfileRepository;
import com.hirelink.domain.student.repository.StudentRegistrationVerificationRepository;

class StudentBadgeServiceTest {

	@Test
	void activeStatusesLoadsRegistrationsAndDocumentsOnceForAllStudents() {
		var users = mock(UserAccountRepository.class);
		var profiles = mock(StudentProfileRepository.class);
		var registrations = mock(StudentRegistrationVerificationRepository.class);
		var documents = mock(StudentEnrollmentDocumentRepository.class);
		var snapshots = mock(StudentWorkingConditionsSnapshotService.class);
		var service = new StudentBadgeService(users, profiles, registrations, documents, snapshots);
		var active = profile(1L);
		var expired = profile(2L);
		var nonD2 = profile(3L);
		var registrationRows = List.of(
				registration(1L, "D-2", LocalDate.now().plusDays(1)),
				registration(2L, "D-2", LocalDate.now().minusDays(1)),
				registration(3L, "D-10", LocalDate.now().plusDays(1)));
		var documentRows = List.of(
				document(1L, "ENROLLMENT"), document(1L, "TRANSCRIPT"), document(1L, "TOPIK"),
				document(2L, "ENROLLMENT"), document(2L, "TRANSCRIPT"), document(2L, "TOPIK"),
				document(3L, "ENROLLMENT"), document(3L, "TRANSCRIPT"), document(3L, "TOPIK"));
		when(registrations.findAllById(any())).thenReturn(registrationRows);
		when(documents.findAllByUserIdIn(any())).thenReturn(documentRows);

		var result = service.activeStatuses(List.of(active, expired, nonD2));

		assertThat(result).containsEntry(1L, true).containsEntry(2L, false).containsEntry(3L, false);
		verify(registrations).findAllById(any());
		verify(documents).findAllByUserIdIn(any());
	}

	private StudentProfile profile(long id) {
		var profile = mock(StudentProfile.class);
		when(profile.getId()).thenReturn(id);
		when(profile.getHirelinkBadgeIssuedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
		return profile;
	}

	private StudentRegistrationVerification registration(long id, String visaCode, LocalDate expiry) {
		var registration = mock(StudentRegistrationVerification.class);
		when(registration.getUserId()).thenReturn(id);
		when(registration.getCardVerifiedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
		when(registration.getVisaCode()).thenReturn(visaCode);
		when(registration.getStayExpiresOn()).thenReturn(expiry);
		return registration;
	}

	private StudentEnrollmentDocument document(long id, String type) {
		var document = mock(StudentEnrollmentDocument.class);
		when(document.getUserId()).thenReturn(id);
		when(document.getDocumentType()).thenReturn(type);
		when(document.getRegisteredAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
		when(document.getObjectKey()).thenReturn(type.toLowerCase() + "/" + id + "/file");
		return document;
	}
}
