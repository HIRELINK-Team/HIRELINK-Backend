package com.hirelink.domain.member.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.hirelink.domain.auth.repository.AuthAccountRepository;
import com.hirelink.domain.auth.repository.RefreshTokenRepository;
import com.hirelink.domain.auth.repository.SocialAuthSessionRepository;
import com.hirelink.domain.auth.service.ProviderUnlinkClient;
import com.hirelink.domain.member.repository.EmployerWithdrawalCleanupRepository;
import com.hirelink.domain.member.repository.UserAccountRepository;

@Service
public class EmployerWithdrawalFinalizer {
    private final UserAccountRepository users;
    private final AuthAccountRepository accounts;
    private final SocialAuthSessionRepository sessions;
    private final RefreshTokenRepository tokens;
    private final ProviderUnlinkClient unlink;
    private final EmployerWithdrawalCleanupRepository cleanup;
    private final Clock clock;

    public EmployerWithdrawalFinalizer(UserAccountRepository users, AuthAccountRepository accounts,
            SocialAuthSessionRepository sessions, RefreshTokenRepository tokens, ProviderUnlinkClient unlink,
            EmployerWithdrawalCleanupRepository cleanup, Clock clock) {
        this.users=users; this.accounts=accounts; this.sessions=sessions; this.tokens=tokens;
        this.unlink=unlink; this.cleanup=cleanup; this.clock=clock;
    }

    @Transactional(timeout=120)
    public Instant finalizeDue(Long userId) {
        // Match OAuth lock order: provider identity, then user. Re-read connections after acquiring locks.
        var connections=accounts.findAllByUserAccountIdOrderById(userId);
        connections.stream().map(a -> a.getProvider().name()+":"+a.getProviderUserId()).sorted()
                .forEach(identity -> sessions.lockIdentity(hash(identity)));
        var user=users.findByIdForUpdate(userId).orElseThrow();
        Instant now=Instant.now(clock);
        if (!user.isEmployerFinalizationDue(now)) return user.getWithdrawalFinalizedAt();
        if (cleanup.hasLegacyOriginal(userId)) throw new IllegalStateException("Legacy business document cleanup required");
        connections=accounts.findAllByUserAccountIdOrderById(userId);
        for (var account : connections) {
            unlink.unlink(account);
            sessions.deleteByIdentity(account.getProvider().name(),account.getProviderUserId());
            cleanup.clearIdentityData(account.getProvider().name(),account.getProviderUserId(),
                    hash(account.getProvider().name()+":"+account.getProviderUserId()));
        }
        now=Instant.now(clock);
        cleanup.purge(userId,now);
        tokens.deleteAllByUserAccountId(userId);
        accounts.deleteAll(connections);
        user.finalizeEmployerWithdrawal(now);
        return now;
    }

    private String hash(String identity) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
}
