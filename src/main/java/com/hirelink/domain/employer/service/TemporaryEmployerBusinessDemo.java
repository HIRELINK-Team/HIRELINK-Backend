package com.hirelink.domain.employer.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.member.entity.UserAccount;

/** 임시 시연 코드. 제거 범위는 docs/demo-employer-onboarding.md 참고. */
@Service
public class TemporaryEmployerBusinessDemo {
    public static final String EMAIL = "sunny047069@gmail.com";
    private static final String NUMBER = "3124578124";
    private final JdbcTemplate jdbc;
    private final com.hirelink.domain.auth.service.RegistrationCipher cipher;

    public TemporaryEmployerBusinessDemo(JdbcTemplate jdbc, com.hirelink.domain.auth.service.RegistrationCipher cipher) {
        this.jdbc = jdbc; this.cipher = cipher;
    }

    // SocialLoginConfig에서 검증된 OIDC 이메일만 전달한다. 요청 본문의 이메일은 사용하지 않는다.
    public void recordLogin(AuthProvider provider, String subject, MemberRole role, String verifiedEmail, String refreshToken) {
        if (provider == AuthProvider.GOOGLE && role == MemberRole.EMPLOYER
                && EMAIL.equalsIgnoreCase(verifiedEmail)) {
            String encrypted = refreshToken == null || refreshToken.isBlank() ? null
                    : cipher.encrypt(refreshToken, "employer-demo:GOOGLE:" + subject);
            jdbc.update("insert into temporary_employer_business_demo(provider_user_id,refresh_token) values (?,?) "
                    + "on conflict(provider_user_id) do update set refresh_token=coalesce(excluded.refresh_token,temporary_employer_business_demo.refresh_token)",
                    subject, encrypted);
        }
    }

    public boolean allows(UserAccount user, String normalizedNumber) {
        if (user.isWithdrawn() || user.getRole() != MemberRole.EMPLOYER || !user.isPhoneVerified()
                || !EMAIL.equalsIgnoreCase(user.getEmail()) || !NUMBER.equals(normalizedNumber)) {
            return false;
        }
        return jdbc.queryForObject("select count(*) from auth_account a join temporary_employer_business_demo d "
                + "on d.provider_user_id=a.provider_user_id where a.user_id=? and a.provider='GOOGLE'",
                Long.class, user.getId()) > 0;
    }
}
