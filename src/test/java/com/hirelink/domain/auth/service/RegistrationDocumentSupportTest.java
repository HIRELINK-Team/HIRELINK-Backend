package com.hirelink.domain.auth.service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import com.hirelink.global.exception.SocialAuthException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RegistrationDocumentSupportTest {
    private static final byte[] WEBP = {82, 73, 70, 70, 4, 0, 0, 0, 87, 69, 66, 80};

    @Test
    void acceptsWebpSignatureAndKeepsFiveMegabyteBoundary() {
        byte[] maxSize = Arrays.copyOf(WEBP, 5 * 1024 * 1024);
        assertThat(RegistrationDocumentSupport.readImage(file("image/webp", maxSize))).isEqualTo(maxSize);
        assertRejected("image/webp", Arrays.copyOf(maxSize, maxSize.length + 1), false, "FILE_TOO_LARGE");
    }

    @Test
    void rejectsWrongMimeTruncatedHeaderAndOtherRiffFiles() {
        assertRejected("image/png", WEBP, false, "UNSUPPORTED_FILE_TYPE");
        assertRejected("image/webp", Arrays.copyOf(WEBP, 11), false, "UNSUPPORTED_FILE_TYPE");
        byte[] wave = WEBP.clone();
        wave[9] = 'A';
        wave[10] = 'V';
        wave[11] = 'E';
        assertRejected("image/webp", wave, false, "UNSUPPORTED_FILE_TYPE");
        assertRejected("image/webp", new byte[]{1, 2, 3}, false, "UNSUPPORTED_FILE_TYPE");
        assertRejected("image/webp", new byte[0], false, "INVALID_INPUT");
    }

    @Test
    void keepsStayDocumentPdfOnly() {
        assertRejected("image/webp", WEBP, true, "UNSUPPORTED_FILE_TYPE");
        byte[] pdf = "%PDF-test".getBytes(StandardCharsets.US_ASCII);
        assertThat(RegistrationDocumentSupport.readFile(file("application/pdf", pdf), true)).isEqualTo(pdf);
        assertRejected("application/pdf", pdf, false, "UNSUPPORTED_FILE_TYPE");
    }

    private static MockMultipartFile file(String type, byte[] bytes) {
        return new MockMultipartFile("file", "test-file", type, bytes);
    }

    private static void assertRejected(String type, byte[] bytes, boolean document, String code) {
        assertThatThrownBy(() -> RegistrationDocumentSupport.readFile(file(type, bytes), document))
                .isInstanceOfSatisfying(SocialAuthException.class, error -> assertThat(error.getCode()).isEqualTo(code));
    }
}
