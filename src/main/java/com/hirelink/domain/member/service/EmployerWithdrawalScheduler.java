package com.hirelink.domain.member.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.hirelink.domain.member.repository.UserAccountRepository;

@Component
@ConditionalOnProperty(name="auth.withdrawal.employer-enabled",havingValue="true")
public class EmployerWithdrawalScheduler {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(EmployerWithdrawalScheduler.class);
    private final UserAccountRepository users;
    private final EmployerWithdrawalFinalizer finalizer;
    private final Clock clock;

    public EmployerWithdrawalScheduler(UserAccountRepository users, EmployerWithdrawalFinalizer finalizer, Clock clock) {
        this.users=users; this.finalizer=finalizer; this.clock=clock;
    }

    @Scheduled(fixedDelayString="${auth.withdrawal.cleanup-delay:60000}",initialDelayString="${auth.withdrawal.cleanup-initial-delay:60000}")
    public void cleanup() {
        for (var user : users.findEmployersDueForWithdrawal(Instant.now(clock).minus(Duration.ofDays(30)))) {
            try { finalizer.finalizeDue(user.getId()); }
            catch (RuntimeException ex) { log.warn("Employer withdrawal cleanup incomplete; retry scheduled"); }
        }
    }
}
