package com.hirelink.domain.member.repository;

import java.sql.Timestamp;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EmployerWithdrawalCleanupRepository {
    private final JdbcTemplate jdbc;

    public EmployerWithdrawalCleanupRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean hasLegacyOriginal(Long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists(select 1 from workplace where employer_user_id=?
                and business_registration_file_key is not null)
            """, Boolean.class, userId));
    }

    public void clearIdentityData(String provider, String subject, String identityHash) {
        jdbc.update("delete from phone_verification_send_attempt where signup_identity=?", identityHash);
        if ("GOOGLE".equals(provider)) {
            jdbc.update("delete from temporary_employer_business_demo where provider_user_id=?", subject);
        }
    }

    public void purge(Long userId, Instant now) {
        for (String table : java.util.List.of("employer_onboarding_attempt", "user_term_agreement",
                "phone_verification", "phone_verification_send_attempt")) {
            jdbc.update("delete from " + table + " where user_id=?", userId);
        }
        jdbc.update("update employer_profile set position=null, onboarding_completed_at=null where id=?", userId);
        jdbc.update("""
            update workplace set workplace_name=null, representative_name=null,
                business_registration_number=null, business_registration_file_key=null,
                workplace_address=null, workplace_base_address=null, workplace_address_detail=null,
                latitude=null, longitude=null, employee_count_range=null, personal_data_purged_at=?
            where employer_user_id=?
            """, Timestamp.from(now), userId);
    }
}
