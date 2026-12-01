package com.hirelink.domain.student.service;

import java.time.Clock;
import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hirelink.domain.employmentmatch.repository.EmploymentMatchRepository;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.student.dto.StudentWorkingConditionsResponse;
import com.hirelink.domain.student.repository.StudentProfileRepository;
import com.hirelink.global.exception.EmploymentMatchNotFoundException;
import com.hirelink.global.exception.StudentDocumentException;
import com.hirelink.global.exception.WithdrawnAccountException;

@Service
public class EmployerStudentWorkingConditionsService {
    private final UserAccountRepository users;
    private final EmploymentMatchRepository matches;
    private final StudentProfileRepository profiles;
    private final StudentBadgeService badges;
    private final StudentWorkingConditionsSnapshotService snapshots;
    private final Clock clock;

    public EmployerStudentWorkingConditionsService(UserAccountRepository users, EmploymentMatchRepository matches,
            StudentProfileRepository profiles, StudentBadgeService badges,
            StudentWorkingConditionsSnapshotService snapshots, Clock clock) {
        this.users = users;
        this.matches = matches;
        this.profiles = profiles;
        this.badges = badges;
        this.snapshots = snapshots;
        this.clock = clock;
    }

    @Transactional
    public StudentWorkingConditionsResponse current(Long employerId, Long matchId) {
        var employer = users.findById(employerId)
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException("로그인이 필요합니다."));
        if (employer.isWithdrawn()) { throw new WithdrawnAccountException(); }
        if (employer.getRole() != MemberRole.EMPLOYER) { throw denied(); }

        var match = matches.findActiveById(matchId).orElseThrow(EmploymentMatchNotFoundException::new);
        var application = match.getEmploymentOffer().getApplication();
        if (!application.getJobPosting().getWorkplace().getEmployerUser().getId().equals(employerId)) {
            throw denied();
        }

        // 서류 확정·배지 갱신과 같은 회원 잠금 아래에서 현재 상태를 읽고 계산 결과를 저장한다.
        Long studentId = application.getStudentProfile().getId();
        var student = users.findByIdForUpdate(studentId).orElseThrow(this::denied);
        // 기존 사업주 증명서 열람과 동일하게 학생의 30일 복구 기한을 적용한다.
        if (student.getRole() != MemberRole.STUDENT || student.getWithdrawalFinalizedAt() != null
                || (student.isWithdrawn() && !student.canRestore(Instant.now(clock)))) { throw denied(); }

        var profile = profiles.findById(studentId).orElseThrow(WorkingTimeCalculator::incomplete);
        if (!badges.status(profile).active()) {
            throw new StudentDocumentException(HttpStatus.FORBIDDEN, "ACTIVE_BADGE_REQUIRED",
                    "현재 유효한 HIRELINK 인증 배지가 필요합니다.");
        }
        return snapshots.refresh(profile);
    }

    private AccessDeniedException denied() {
        return new AccessDeniedException("해당 유학생의 근로자격 분석을 조회할 수 없습니다.");
    }
}
