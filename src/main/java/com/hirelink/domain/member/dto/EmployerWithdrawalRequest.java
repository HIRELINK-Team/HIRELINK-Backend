package com.hirelink.domain.member.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Schema(description = "사업주 탈퇴 신청. 30일 보관 동의를 생략하지 않고 명시한다.")
public record EmployerWithdrawalRequest(
        @NotNull @AssertTrue @Schema(description = "필수 탈퇴 유의사항 동의", example = "true") Boolean confirmed,
        @NotNull @Schema(description = "true: 30일 복구 가능, false: 복구 기간 없이 최종 정리", example = "true") Boolean retainForRecovery,
        @NotEmpty @Size(max = 4) @Schema(description = "탈퇴 사유. 최소 하나, 중복 없이 복수 선택", example = "[\"NO_LONGER_HIRING\"]") List<@NotNull Reason> reasons,
        @Size(max = 100) @Schema(description = "OTHER 선택 시 공백 아닌 내용 필수, 최대 100자. OTHER 미선택 시 생략") String otherReason) {
    public enum Reason {
        NO_LONGER_HIRING, NO_SUITABLE_STUDENTS, DIFFICULT_TO_USE, OTHER
    }
}
