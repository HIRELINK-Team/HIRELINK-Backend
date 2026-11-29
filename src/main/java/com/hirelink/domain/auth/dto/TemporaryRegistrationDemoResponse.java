package com.hirelink.domain.auth.dto;

import java.time.Instant;
import java.time.LocalDate;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "지정된 유학생 계정의 시연 전용 등록증 결과. 날짜와 일련번호는 표시용 더미이며 OCR·실제 진위 확인 결과가 아니다. 일반 등록증 API에는 적용하지 않는다.")
public record TemporaryRegistrationDemoResponse(
        @Schema(description = "표시용 더미 일련번호. 선행 0을 유지하는 문자열", example = "00000000001", requiredMode = Schema.RequiredMode.REQUIRED)
        String serialNumber,
        @Schema(description = "시연용 카드 만료일", example = "2027-12-31", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate stayExpiresOn,
        @Schema(description = "시연용 등록증 준비 완료 여부. 실제 카드 진위 확인을 의미하지 않음", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
        boolean cardVerified,
        @Schema(description = "시연에서는 PDF 인증을 하지 않으므로 false", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
        boolean stayDocumentVerified,
        @Schema(description = "시연에서는 추가 PDF 확인을 요구하지 않으므로 false", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
        boolean requiresStayDocument,
        @Schema(description = "기존 가입 세션 만료 시각. 시연 API 재호출로 연장하지 않음", requiredMode = Schema.RequiredMode.REQUIRED)
        Instant signupExpiresAt,
        @Schema(description = "시연용 발급일자", example = "2024-01-01", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate issueDate,
        @Schema(description = "시연용 허가일자", example = "2027-12-01", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate permitDate,
        @Schema(description = "시연용 신고일. 발급일자와 동일", example = "2024-01-01", requiredMode = Schema.RequiredMode.REQUIRED)
        LocalDate reportDate) {
    @Override public String toString() { return "TemporaryRegistrationDemoResponse[redacted]"; }
}
