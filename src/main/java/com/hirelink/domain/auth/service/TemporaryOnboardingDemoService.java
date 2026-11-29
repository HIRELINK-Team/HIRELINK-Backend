package com.hirelink.domain.auth.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.hirelink.domain.auth.dto.RegistrationVerificationResponse;
import com.hirelink.domain.auth.entity.SocialSignupRegistration;
import com.hirelink.domain.auth.repository.SocialSignupRegistrationRepository;
import tools.jackson.databind.ObjectMapper;

@Service
public class TemporaryOnboardingDemoService {
    private final SocialAuthService auth;
    private final SocialSignupRegistrationService registration;
    private final TemporaryOnboardingDemoRegistry demo;
    private final SocialSignupRegistrationRepository registrations;
    private final RegistrationCipher cipher;
    private final ObjectMapper mapper;

    public TemporaryOnboardingDemoService(SocialAuthService auth, SocialSignupRegistrationService registration,
            TemporaryOnboardingDemoRegistry demo, SocialSignupRegistrationRepository registrations,
            RegistrationCipher cipher, ObjectMapper mapper) {
        this.auth=auth; this.registration=registration; this.demo=demo;
        this.registrations=registrations; this.cipher=cipher; this.mapper=mapper;
    }

    @Transactional
    public boolean available(String token) {
        return TemporaryOnboardingDemoRegistry.eligible(auth.requireSignupSession(token));
    }

    @Transactional
    public RegistrationVerificationResponse prepare(String token) {
        var session = auth.requireSignupSession(token);
        demo.requireResetReady(session);
        // Reuse the normal enabled/consent/cipher checks. Phone verification remains mandatory.
        registration.requireSession(token);
        var data = registrations.findById(session.getTokenHash())
                .orElseGet(() -> new SocialSignupRegistration(session.getTokenHash()));
        if (data.getCardVerifiedAt() == null) {
            var payload = mapper.createObjectNode().put("name", "NGUYEN MINH AN")
                    .put("nationalityCode", "VN").put("visaCode", "D-2");
            data.resetFront();
            data.verify(cipher.encrypt(mapper.writeValueAsString(payload), session.getTokenHash()),
                    LocalDate.now(ZoneId.of("Asia/Seoul")).plusYears(1), Instant.now());
            registrations.saveAndFlush(data);
        }
        return new RegistrationVerificationResponse(null, data.getStayExpiresOn(), true, false, false, session.getExpiresAt());
    }
}
