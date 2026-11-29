package com.hirelink.domain.member.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.jpa.repository.JpaRepository;

import com.hirelink.domain.member.entity.UserAccount;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select user from UserAccount user where user.id = :id")
	Optional<UserAccount> findByIdForUpdate(@Param("id") Long id);
    @Query(value="select * from user_account where role='STUDENT' and withdrawal_requested_at < :deadline and withdrawal_finalized_at is null order by withdrawal_requested_at limit 20", nativeQuery=true)
	java.util.List<UserAccount> findTop20ByWithdrawalRequestedAtBeforeAndWithdrawalFinalizedAtIsNullOrderByWithdrawalRequestedAt(@Param("deadline") java.time.Instant deadline);
    @Query(value="""
        select * from user_account where role='EMPLOYER' and withdrawal_requested_at is not null
        and withdrawal_finalized_at is null
        and (employer_recovery_consented is not true or withdrawal_requested_at <= :deadline)
        order by withdrawal_requested_at, id limit 20
        """, nativeQuery=true)
    java.util.List<UserAccount> findEmployersDueForWithdrawal(@Param("deadline") java.time.Instant deadline);
	boolean existsByEmail(String email);
	boolean existsByPhoneNumberAndWithdrawalFinalizedAtIsNull(String phoneNumber);
	boolean existsByPhoneNumberAndIdNotAndWithdrawalFinalizedAtIsNull(String phoneNumber, Long id);
	java.util.List<UserAccount> findTop20ByWithdrawalRetainUntilLessThanEqualAndRetainedDataPurgedAtIsNullOrderByWithdrawalRetainUntil(java.time.Instant now);
}
