package com.hirelink.domain.student.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.hirelink.domain.employmentmatch.repository.EmploymentMatchRepository;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.entity.UserAccount;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.student.client.StudentDocumentStorageClient;
import com.hirelink.domain.student.dto.StudentDocumentContent;
import com.hirelink.domain.student.dto.EmployerStudentDocumentsResponse;
import com.hirelink.domain.student.dto.EmployerStudentDocumentsResponse.Document;
import com.hirelink.domain.student.entity.StudentDocumentId;
import com.hirelink.domain.student.entity.StudentEnrollmentDocument;
import com.hirelink.domain.student.repository.StudentEnrollmentDocumentRepository;
import com.hirelink.domain.student.repository.StudentRegistrationVerificationRepository;
import com.hirelink.global.exception.EmploymentMatchNotFoundException;
import com.hirelink.global.exception.StudentDocumentException;
import com.hirelink.global.exception.WithdrawnAccountException;

@Service
public class EmployerStudentDocumentService {
	private final UserAccountRepository users;
	private final EmploymentMatchRepository matches;
	private final StudentEnrollmentDocumentRepository documents;
	private final StudentRegistrationVerificationRepository registrations;
	private final StudentDocumentStorageClient storage;
	private final Clock clock;

	public EmployerStudentDocumentService(UserAccountRepository users, EmploymentMatchRepository matches,
			StudentEnrollmentDocumentRepository documents, StudentRegistrationVerificationRepository registrations,
			StudentDocumentStorageClient storage, Clock clock) {
		this.users = users;
		this.matches = matches;
		this.documents = documents;
		this.registrations = registrations;
		this.storage = storage;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public StudentDocumentContent read(Long employerId, Long matchId, String kind) {
		validateEmployer(employerId);
		if (!Set.of("enrollment", "transcript", "topik").contains(kind)) {
			throw new StudentDocumentException(HttpStatus.BAD_REQUEST, "INVALID_DOCUMENT_TYPE", "서류 종류를 확인해주세요.");
		}
		UserAccount student = matchedStudent(employerId, matchId);
		var document = documents.findById(new StudentDocumentId(student.getId(), kind.toUpperCase(Locale.ROOT)))
				.orElseThrow(this::notRegistered);
		if (!isRegistered(document)) { throw notRegistered(); }
		if (!hasExpectedKey(document, student.getId(), kind)) {
			throw new StudentDocumentException(HttpStatus.BAD_GATEWAY, "STUDENT_DOCUMENT_STORAGE_FAILED", "서류 저장소를 이용할 수 없습니다.");
		}
		return storage.download(document.getObjectKey());
	}

	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public EmployerStudentDocumentsResponse status(Long employerId, Long matchId) {
		validateEmployer(employerId);
		Long studentId = matchedStudent(employerId, matchId).getId();
		List<Document> result = new ArrayList<>();
		var registration = registrations.findById(studentId).orElse(null);
		boolean registered = registration != null && registration.getCardVerifiedAt() != null
				&& registration.getRegisteredAt() != null;
		result.add(new Document("registration", registered,
				registered ? registration.getRegisteredAt() : null,
				registered ? registration.getStayExpiresOn() : null, false));
		var confirmed = documents.findAllByUserId(studentId).stream()
				.filter(this::isRegistered)
				.collect(Collectors.toMap(StudentEnrollmentDocument::getDocumentType, Function.identity()));
		for (String kind : List.of("enrollment", "transcript", "topik")) {
			var document = confirmed.get(kind.toUpperCase(Locale.ROOT));
			result.add(new Document(kind, document != null,
					document != null ? document.getRegisteredAt() : null, null,
					document != null && hasExpectedKey(document, studentId, kind)));
		}
		return new EmployerStudentDocumentsResponse(matchId, result.size(),
				(int) result.stream().filter(Document::registered).count(), List.copyOf(result));
	}

	private void validateEmployer(Long employerId) {
		UserAccount employer = users.findById(employerId)
				.orElseThrow(() -> new AuthenticationCredentialsNotFoundException("로그인이 필요합니다."));
		if (employer.isWithdrawn()) { throw new WithdrawnAccountException(); }
		if (employer.getRole() != MemberRole.EMPLOYER) { throw denied(); }
	}

	private UserAccount matchedStudent(Long employerId, Long matchId) {
		var match = matches.findActiveById(matchId).orElseThrow(EmploymentMatchNotFoundException::new);
		var application = match.getEmploymentOffer().getApplication();
		if (!application.getJobPosting().getWorkplace().getEmployerUser().getId().equals(employerId)) {
			throw denied();
		}
		UserAccount student = application.getStudentProfile().getUserAccount();
		if (student.getRole() != MemberRole.STUDENT || student.getWithdrawalFinalizedAt() != null
				|| (student.isWithdrawn() && !student.canRestore(Instant.now(clock)))) { throw denied(); }

		return student;
	}

	private boolean isRegistered(StudentEnrollmentDocument document) {
		return document.getRegisteredAt() != null && document.getObjectKey() != null;
	}

	private boolean hasExpectedKey(StudentEnrollmentDocument document, Long studentId, String kind) {
		return document.getObjectKey().startsWith(kind + "/" + studentId + "/");
	}

	private AccessDeniedException denied() {
		return new AccessDeniedException("해당 서류를 열람할 수 없습니다.");
	}

	private StudentDocumentException notRegistered() {
		return new StudentDocumentException(HttpStatus.NOT_FOUND, "DOCUMENT_NOT_REGISTERED", "최종 등록한 서류가 없습니다.");
	}
}
