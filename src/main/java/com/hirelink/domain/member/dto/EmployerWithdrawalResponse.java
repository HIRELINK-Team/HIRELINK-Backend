package com.hirelink.domain.member.dto;

import java.time.Instant;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "사업주 탈퇴 처리 결과. 내부 계정 상태를 화면용 상태명으로 제공하지 않는다.")
public record EmployerWithdrawalResponse(
        @Schema(description = "탈퇴 신청 시각") Instant requestedAt,
        @Schema(description = "복구 가능 기한(미포함). 즉시 탈퇴는 null", nullable = true) Instant recoveryDeadline,
        @Schema(description = "연결 해제와 정보 정리를 완료한 시각. 미완료 시 null", nullable = true) Instant finalizedAt,
        @Schema(description = "즉시 탈퇴 외부 정리 실패로 재시도 중인지 여부. true여도 복구할 수 없음") boolean cleanupPending) {
}
