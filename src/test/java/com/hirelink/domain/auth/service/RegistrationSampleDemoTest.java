package com.hirelink.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

import com.hirelink.global.exception.SocialAuthException;

import static org.assertj.core.api.Assertions.*;

class RegistrationSampleDemoTest {

    private static final byte[] FRONT = "synthetic-front".getBytes(StandardCharsets.UTF_8);
    private static final byte[] BACK = "synthetic-back".getBytes(StandardCharsets.UTF_8);

    @Test
    void matchesExactBytesAndRequiresTheSameConfiguredPair() throws Exception {
        var mode = new RegistrationSampleDemo(true, digest(FRONT).toUpperCase(), digest(BACK));
        assertThat(mode.matchesFront(FRONT)).isTrue();
        assertThat(mode.matchesFront(BACK)).isFalse();
        assertThat(mode.matchesFront("synthetic-front ".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThatCode(() -> mode.requireBack(mode.sampleSet(), BACK)).doesNotThrowAnyException();
        assertThatThrownBy(() -> mode.requireBack(mode.sampleSet(), FRONT)).isInstanceOf(SocialAuthException.class);
        var changed = new RegistrationSampleDemo(true, digest(BACK), digest(FRONT));
        assertThatThrownBy(() -> changed.requireActive(mode.sampleSet())).isInstanceOf(SocialAuthException.class);
    }

    @Test
    void disabledModeCannotAcceptSamplesOrAnOldMarker() throws Exception {
        var active = new RegistrationSampleDemo(true, digest(FRONT), digest(BACK));
        var disabled = new RegistrationSampleDemo(false, "", "");
        assertThat(disabled.matchesFront(FRONT)).isFalse();
        assertThatThrownBy(() -> disabled.requireActive(active.sampleSet())).isInstanceOf(SocialAuthException.class);
    }

    @Test
    void invalidEnabledConfigurationFailsClosed() throws Exception {
        assertThatThrownBy(() -> new RegistrationSampleDemo(true, "", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegistrationSampleDemo(true, "z".repeat(64), digest(BACK))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RegistrationSampleDemo(true, digest(FRONT), digest(FRONT))).isInstanceOf(IllegalArgumentException.class);
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
