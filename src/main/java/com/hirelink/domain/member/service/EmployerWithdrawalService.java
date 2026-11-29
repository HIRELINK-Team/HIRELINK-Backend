package com.hirelink.domain.member.service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hirelink.domain.auth.repository.AuthAccountRepository;
import com.hirelink.domain.auth.repository.RefreshTokenRepository;
import com.hirelink.domain.auth.service.ProviderTokenProtector;
import com.hirelink.domain.auth.service.ProviderUnlinkClient;
import com.hirelink.domain.member.dto.EmployerWithdrawalRequest;
import com.hirelink.domain.member.dto.EmployerWithdrawalResponse;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.repository.EmployerWithdrawalCleanupRepository;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.global.exception.SocialAuthException;
import com.hirelink.global.exception.WithdrawnAccountException;

@Service
public class EmployerWithdrawalService {
    private final UserAccountRepository users;
    private final AuthAccountRepository accounts;
    private final RefreshTokenRepository tokens;
    private final ProviderTokenProtector protector;
    private final ProviderUnlinkClient unlink;
    private final EmployerWithdrawalCleanupRepository cleanup;
    private final Clock clock;
    private final boolean enabled;

    public EmployerWithdrawalService(UserAccountRepository users, AuthAccountRepository accounts,
            RefreshTokenRepository tokens, ProviderTokenProtector protector, ProviderUnlinkClient unlink,
            EmployerWithdrawalCleanupRepository cleanup, Clock clock,
            @Value("${auth.withdrawal.employer-enabled:false}") boolean enabled) {
        this.users=users; this.accounts=accounts; this.tokens=tokens; this.protector=protector;
        this.unlink=unlink; this.cleanup=cleanup; this.clock=clock; this.enabled=enabled;
    }

    @Transactional
    public EmployerWithdrawalResponse request(Long userId, EmployerWithdrawalRequest request) {
        validate(request);
        var user=users.findByIdForUpdate(userId).orElseThrow(() ->
                new SocialAuthException(HttpStatus.UNAUTHORIZED,"UNAUTHORIZED","로그인이 필요합니다."));
        if (user.getRole()!=MemberRole.EMPLOYER)
            throw new SocialAuthException(HttpStatus.FORBIDDEN,"FORBIDDEN","사업주 본인의 탈퇴만 신청할 수 있습니다.");
        if (user.isWithdrawn()) throw new WithdrawnAccountException();
        if (!enabled) throw new SocialAuthException(HttpStatus.SERVICE_UNAVAILABLE,"WITHDRAWAL_NOT_CONFIGURED","사업주 탈퇴 서비스가 활성화되지 않았습니다.");
        protector.requireReady();
        var connections=accounts.findAllByUserAccountIdOrderById(userId);
        if (connections.isEmpty()) throw new SocialAuthException(HttpStatus.CONFLICT,"SOCIAL_REAUTH_REQUIRED","소셜 계정으로 다시 로그인해주세요.");
        connections.forEach(unlink::requireReady);
        // Current OCR never stores originals. Do not lose a legacy storage pointer without deleting its file.
        if (cleanup.hasLegacyOriginal(userId)) throw new SocialAuthException(HttpStatus.CONFLICT,
                "LEGACY_BUSINESS_DOCUMENT_CLEANUP_REQUIRED","기존 사업자 서류 정리를 위해 운영팀에 문의해주세요.");
        Instant now=Instant.now(clock);
        user.requestEmployerWithdrawal(now, request.retainForRecovery(),
                request.reasons().stream().map(Enum::name).sorted().collect(Collectors.joining(",")),
                request.otherReason()==null ? null : request.otherReason().strip());
        tokens.deleteAllByUserAccountId(userId);
        return new EmployerWithdrawalResponse(now,user.getEmployerRecoveryDeadline(),null,false);
    }

    private void validate(EmployerWithdrawalRequest request) {
        if (request==null || !Boolean.TRUE.equals(request.confirmed()) || request.retainForRecovery()==null
                || request.reasons()==null || request.reasons().isEmpty() || request.reasons().size()>4
                || request.reasons().stream().anyMatch(java.util.Objects::isNull)
                || new HashSet<>(request.reasons()).size()!=request.reasons().size()) throw invalid();
        boolean other=request.reasons().contains(EmployerWithdrawalRequest.Reason.OTHER);
        if (other && (request.otherReason()==null || request.otherReason().isBlank())) throw invalid();
        if (!other && request.otherReason()!=null && !request.otherReason().isBlank()) throw invalid();
        if (request.otherReason()!=null && request.otherReason().length()>100) throw invalid();
    }

    private SocialAuthException invalid() {
        return new SocialAuthException(HttpStatus.BAD_REQUEST,"INVALID_WITHDRAWAL_REQUEST","탈퇴 동의와 사유를 확인해주세요.");
    }
}
