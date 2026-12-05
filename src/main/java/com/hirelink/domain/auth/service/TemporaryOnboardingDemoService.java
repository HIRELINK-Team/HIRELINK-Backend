package com.hirelink.domain.auth.service;

import java.time.Instant;
import static com.hirelink.domain.auth.service.TemporaryRegistrationDemoData.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.hirelink.domain.auth.dto.TemporaryRegistrationDemoResponse;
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
    public TemporaryRegistrationDemoResponse prepare(String token) {
        var session = auth.requireSignupSession(token);
        demo.requireEligible(session);
        // Reuse the normal enabled/consent/cipher checks. Phone verification remains mandatory.
        registration.requireSession(token);
        var data = registrations.findById(session.getTokenHash())
                .orElseGet(() -> new SocialSignupRegistration(session.getTokenHash()));
        if (data.getCardVerifiedAt() == null || !DEMO_STAY_EXPIRES_ON.equals(data.getStayExpiresOn())) {
            Instant verifiedAt = data.getCardVerifiedAt() == null ? Instant.now() : data.getCardVerifiedAt();
            var payload = mapper.createObjectNode().put("name", DEMO_NAME)
                    .put("nationalityCode", DEMO_NATIONALITY).put("visaCode", DEMO_VISA);
            data.resetFront();
            data.verify(cipher.encrypt(mapper.writeValueAsString(payload), session.getTokenHash()),
                    DEMO_STAY_EXPIRES_ON, verifiedAt);
            registrations.saveAndFlush(data);
        }
        return new TemporaryRegistrationDemoResponse(DEMO_SERIAL, data.getStayExpiresOn(),
                true, false, false, session.getExpiresAt(), DEMO_ISSUE_DATE, DEMO_PERMIT_DATE, DEMO_ISSUE_DATE,
                DEMO_NAME, DEMO_NATIONALITY, DEMO_VISA, DEMO_DISPLAY_NUMBER);
    }
}
