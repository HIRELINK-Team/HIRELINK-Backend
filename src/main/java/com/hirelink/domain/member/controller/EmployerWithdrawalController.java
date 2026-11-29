package com.hirelink.domain.member.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.hirelink.domain.member.dto.EmployerWithdrawalRequest;
import com.hirelink.domain.member.dto.EmployerWithdrawalResponse;
import com.hirelink.domain.member.service.EmployerWithdrawalProcessor;
import com.hirelink.global.exception.ErrorResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/employers/me/withdrawal")
@Tag(name="Employer Withdrawal")
public class EmployerWithdrawalController {
    private final EmployerWithdrawalProcessor processor;
    private final boolean secure;

    public EmployerWithdrawalController(EmployerWithdrawalProcessor processor,
            @Value("${auth.cookie.secure:true}") boolean secure) {
        this.processor=processor; this.secure=secure;
    }

    @PostMapping(produces="application/json")
    @Operation(summary="사업주 탈퇴 신청", description="confirmed=true, retainForRecovery 명시, reasons 하나 이상 필수. "
            +"30일 보관 동의 시 신청 시각부터 30일이 지나기 전까지 새 동일 소셜 로그인으로 복구한다. 미동의 시 즉시 복구 불가이며 최종 정리를 시도한다. "
            +"두 경우 모두 모든 로그인 토큰을 무효화한다. 외부 연결 해제 실패는 202로 응답하고 백그라운드에서 재시도한다. "
            +"최종화 시 회원·사업주 프로필·사업장 개인정보를 정리하며 3년 보관은 하지 않는다. 지원·제안·매칭·알림 및 복사된 개인정보는 이 API에서 정리하지 않는다. "
            +"채용 연결 정책 반영 전 운영 활성화 금지: EMPLOYER_WITHDRAWAL_ENABLED 기본 false. 유학생 탈퇴 API는 변경하지 않는다.")
    @ApiResponses({
        @ApiResponse(responseCode="200",description="휴면 시작 또는 즉시 최종 정리 완료",content=@Content(
            schema=@Schema(implementation=EmployerWithdrawalResponse.class),examples={
                @ExampleObject(name="30일 복구",value="{\"requestedAt\":\"2026-11-29T00:00:00Z\",\"recoveryDeadline\":\"2026-12-29T00:00:00Z\",\"finalizedAt\":null,\"cleanupPending\":false}"),
                @ExampleObject(name="즉시 탈퇴",value="{\"requestedAt\":\"2026-11-29T00:00:00Z\",\"recoveryDeadline\":null,\"finalizedAt\":\"2026-11-29T00:00:01Z\",\"cleanupPending\":false}")})),
        @ApiResponse(responseCode="202",description="복구 불가 처리 완료, 외부 정리 재시도 대기",content=@Content(schema=@Schema(implementation=EmployerWithdrawalResponse.class),
            examples=@ExampleObject(value="{\"requestedAt\":\"2026-11-29T00:00:00Z\",\"recoveryDeadline\":null,\"finalizedAt\":null,\"cleanupPending\":true}"))),
        @ApiResponse(responseCode="400",description="동의·사유 누락, 중복 사유, 기타 사유 공백·길이 오류",content=@Content(schema=@Schema(implementation=ErrorResponse.class))),
        @ApiResponse(responseCode="401",description="로그인 필요·이미 무효화된 토큰",content=@Content(schema=@Schema(implementation=ErrorResponse.class))),
        @ApiResponse(responseCode="403",description="사업주 계정 아님",content=@Content(schema=@Schema(implementation=ErrorResponse.class))),
        @ApiResponse(responseCode="409",description="SOCIAL_REAUTH_REQUIRED 또는 LEGACY_BUSINESS_DOCUMENT_CLEANUP_REQUIRED",content=@Content(schema=@Schema(implementation=ErrorResponse.class))),
        @ApiResponse(responseCode="503",description="WITHDRAWAL_NOT_CONFIGURED",content=@Content(schema=@Schema(implementation=ErrorResponse.class)))})
    public ResponseEntity<EmployerWithdrawalResponse> request(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody EmployerWithdrawalRequest request) {
        var result=processor.request(Long.valueOf(jwt.getSubject()),request);
        return ResponseEntity.status(result.cleanupPending() ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .header("Cache-Control","no-store")
                .header("Set-Cookie",ResponseCookie.from("refreshToken","").path("/api/auth")
                        .httpOnly(true).secure(secure).sameSite("Lax").maxAge(0).build().toString())
                .body(result);
    }
}
