package com.hirelink.domain.auth.service;

import java.time.LocalDate;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Temporary fixture shared by the legacy demo endpoint and normal signup uploads. */
final class TemporaryRegistrationDemoData {
    static final String DEMO_NAME = "NGUYEN MINH AN";
    static final String DEMO_NATIONALITY = "VN";
    static final String DEMO_VISA = "D-2";
    static final String DEMO_NUMBER = "0001015000000";
    static final String DEMO_DISPLAY_NUMBER = "000101-5000000";
    static final String DEMO_SERIAL = "00000000001";
    static final LocalDate DEMO_ISSUE_DATE = LocalDate.of(2024, 1, 1);
    static final LocalDate DEMO_PERMIT_DATE = LocalDate.of(2027, 12, 1);
    static final LocalDate DEMO_STAY_EXPIRES_ON = LocalDate.of(2027, 12, 31);

    private TemporaryRegistrationDemoData() { }

    static ObjectNode front(ObjectMapper mapper) {
        return mapper.createObjectNode().put("name", DEMO_NAME).put("nationality", DEMO_NATIONALITY)
                .put("visaCode", DEMO_VISA).put("registrationNumber", DEMO_NUMBER)
                .put("issueDate", DEMO_ISSUE_DATE.toString());
    }

    static ObjectNode back(ObjectMapper mapper) {
        return mapper.createObjectNode().put("serialNumber", DEMO_SERIAL)
                .put("stayExpiresOn", DEMO_STAY_EXPIRES_ON.toString())
                .put("permitDate", DEMO_PERMIT_DATE.toString()).put("reportDate", DEMO_ISSUE_DATE.toString());
    }
}
