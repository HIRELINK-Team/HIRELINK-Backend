package com.hirelink.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.auth.entity.SocialAuthSession;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.global.exception.SocialAuthException;

/** Temporary demo: remove with the files listed in docs/demo-onboarding.md. */
@Component
public class TemporaryOnboardingDemoRegistry {
    public static final String EMAIL = "hirelink04@gmail.com";
    private final JdbcTemplate jdbc;
    private final RegistrationCipher cipher;

    public TemporaryOnboardingDemoRegistry(JdbcTemplate jdbc, RegistrationCipher cipher) {
        this.jdbc = jdbc; this.cipher = cipher;
    }

    public static boolean eligible(AuthProvider provider, MemberRole role, String verifiedEmail) {
        return provider == AuthProvider.GOOGLE && role == MemberRole.STUDENT && EMAIL.equals(verifiedEmail);
    }

    public static boolean eligible(SocialAuthSession session) {
        return eligible(session.getProvider(), session.getRole(), session.getEmail());
    }

    // Called only with the verified OIDC email, under the existing identity lock.
    public void recordLogin(AuthProvider provider, String subject, MemberRole role, String email, String refreshToken) {
        if (!eligible(provider, role, email) || refreshToken == null || refreshToken.isBlank()) return;
        var existing = jdbc.queryForList("select provider_user_id from temporary_onboarding_demo", String.class);
        if (!existing.isEmpty() && !existing.get(0).equals(subject)) throw forbidden();
        int changed = jdbc.update("""
                insert into temporary_onboarding_demo(singleton,provider_user_id,refresh_token) values(true,?,?)
                on conflict(singleton) do update set refresh_token=excluded.refresh_token
                where temporary_onboarding_demo.provider_user_id=excluded.provider_user_id
                """, subject, cipher.encrypt(refreshToken, "demo:GOOGLE:" + subject));
        if (changed != 1) throw forbidden();
    }

    public void requireResetReady(SocialAuthSession session) {
        if (!eligible(session)) throw forbidden();
        if (jdbc.queryForObject("select count(*) from temporary_onboarding_demo where provider_user_id=?", Long.class,
                session.getProviderUserId()) != 1) {
            throw new SocialAuthException(HttpStatus.CONFLICT, "DEMO_GOOGLE_REAUTH_REQUIRED",
                    "시연용 Google 로그인 주소에서 다시 로그인해주세요.");
        }
    }

    public static String identityHash(String subject) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(("GOOGLE:" + subject).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private static SocialAuthException forbidden() {
        return new SocialAuthException(HttpStatus.FORBIDDEN, "DEMO_NOT_ALLOWED", "시연 대상 계정이 아닙니다.");
    }
}
