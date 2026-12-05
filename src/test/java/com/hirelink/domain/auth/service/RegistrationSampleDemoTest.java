package com.hirelink.domain.auth.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.hirelink.global.exception.SocialAuthException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.*;

class RegistrationSampleDemoTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ObjectNode front() {
        return JSON.createObjectNode().put("name", "HONG SAMPLE").put("issueDate", "2023-04-01")
            .put("nationality", "REPUBLIC OF UTOPIA").put("visaCode", "D-8")
            .put("registrationNumber", "1234561234567");
    }

    @Test
    void matchesSampleOcrAndPreservesUncorrectedFields() {
        var mode = new RegistrationSampleDemo(true);
        var original = front();
        assertThat(mode.matchesFront(original)).isTrue();
        var corrected = mode.correctFront(original);
        assertThat(corrected.path("nationality").asString()).isEqualTo("VN");
        assertThat(corrected.path("visaCode").asString()).isEqualTo("D-2");
        assertThat(corrected.path("registrationNumber").asString()).isEqualTo("0001015000000");
        assertThat(corrected.path("name")).isEqualTo(original.path("name"));
        assertThat(corrected.path("issueDate")).isEqualTo(original.path("issueDate"));
        assertThat(original.path("nationality").asString()).isEqualTo("REPUBLIC OF UTOPIA");
    }

    @ParameterizedTest
    @CsvSource({"nationality,VIETNAM", "visaCode,D-2", "registrationNumber,0001015000000"})
    void partialFrontMatchDoesNotQualify(String field, String value) {
        assertThat(new RegistrationSampleDemo(true).matchesFront(front().put(field, value))).isFalse();
    }

    @Test
    void backRequiresSampleSerialAndMissingSerialFails() {
        var mode = new RegistrationSampleDemo(true);
        assertThatCode(() -> mode.requireBack(mode.sampleSet(), JSON.createObjectNode()
            .put("serialNumber", "10231111111"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> mode.requireBack(mode.sampleSet(), JSON.createObjectNode()
            .put("serialNumber", "00000000001"))).isInstanceOf(SocialAuthException.class);
        assertThatThrownBy(() -> mode.requireBack(mode.sampleSet(), JSON.createObjectNode()))
            .isInstanceOf(SocialAuthException.class);
    }

    @Test
    void disabledModeAndLegacySessionCannotAcceptSamples() {
        var active = new RegistrationSampleDemo(true);
        var disabled = new RegistrationSampleDemo(false);
        assertThat(disabled.matchesFront(front())).isFalse();
        assertThatThrownBy(() -> disabled.requireActive(active.sampleSet())).isInstanceOf(SocialAuthException.class);
        assertThatThrownBy(() -> active.requireActive("a".repeat(64) + ":" + "b".repeat(64)))
            .isInstanceOf(SocialAuthException.class);
    }
}
