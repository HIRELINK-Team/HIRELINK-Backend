package com.hirelink.domain.auth.controller;

import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.hirelink.domain.auth.dto.TemporaryRegistrationDemoResponse;
import com.hirelink.domain.auth.service.TemporaryOnboardingDemoService;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.global.security.SocialLoginCookie;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name="Temporary Onboarding Demo", description="시연 종료 후 제거할 임시 API. 일반 회원 탈퇴 기능과 무관")
@SecurityRequirements
@RequestMapping("/api/auth/social/demo")
public class TemporaryOnboardingDemoController {
    private final SocialAuthController social;
    private final TemporaryOnboardingDemoService demo;
    public TemporaryOnboardingDemoController(SocialAuthController social, TemporaryOnboardingDemoService demo) {
        this.social=social; this.demo=demo;
    }

    @GetMapping("/google")
    @Operation(summary="임시 온보딩 시연 Google 로그인 시작", description="전체 페이지 이동. Google 연결 해제를 위한 offline 동의를 요청한다. 다른 계정으로 로그인해도 시연 권한은 부여하지 않는다.")
    public ResponseEntity<Void> start(@Parameter(hidden=true) @CookieValue(name=SocialLoginCookie.NAME,required=false) String previous) {
        var original=social.start("google", MemberRole.STUDENT, previous);
        return ResponseEntity.status(302).headers(original.getHeaders())
                .location(URI.create("/api/auth/social/authorize/google?role=STUDENT&onboardingDemo=true")).build();
    }

    @GetMapping("/employer/google")
    @Operation(summary="임시 사업주 반복 시연 Google 로그인 시작", description="전체 페이지 이동. 사업주 시연 계정의 반복 초기화·Google 연결 해제에 필요한 offline 동의를 요청한다. 권한은 검증된 지정 Google 이메일·사업주 역할에만 부여한다. 초기화는 서버 CLI에서만 실행하며 이 API로 데이터를 삭제하지 않는다.")
    public ResponseEntity<Void> startEmployer(@Parameter(hidden=true) @CookieValue(name=SocialLoginCookie.NAME,required=false) String previous) {
        var original=social.start("google", MemberRole.EMPLOYER, previous);
        return ResponseEntity.status(302).headers(original.getHeaders())
                .location(URI.create("/api/auth/social/authorize/google?role=EMPLOYER&employerOnboardingDemo=true")).build();
    }

    @GetMapping("/registration")
    @Operation(summary="임시 등록증 시연 대상 여부", description="일반 Google 로그인 후에도 신규 가입 세션에서 호출 가능. 대상만 available=true. 이 조회로 인증 결과나 계정을 만들지 않는다. 일반 계정은 false.")
    public ResponseEntity<Availability> available(@Parameter(hidden=true) @CookieValue(name=SocialLoginCookie.NAME,required=false) String token) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(new Availability(demo.available(token)));
    }

    @PostMapping("/registration")
    @Operation(summary="임시 시연용 외국인등록증 인증 결과 준비", description="본문 없음. 지정된 Google 유학생 계정만 허용. 필수 약관 동의 후 호출하며 기존 가입 쿠키 및 CSRF 쿠키/헤더가 필요하다. OCR·진위 조회를 호출하지 않고 NGUYEN MINH AN/VN/D-2/시연용 만료일 2027-12-31을 사용한다. 이름·국적 코드·체류자격·표시용 가짜 등록번호 전체와 발급일·신고일 2024-01-01, 허가일 2027-12-01, 표시용 더미 일련번호를 반환한다. 일반 Google 로그인으로 만든 가입 세션도 허용하며 초기화용 offline 권한을 요구하지 않는다. 같은 가입 초안의 기존 만료일도 재호출 시 갱신한다. 전화번호 인증·나머지 서류·온보딩은 생략하지 않는다. 계정·JWT를 생성하지 않는다. 일반 계정은 403 DEMO_NOT_ALLOWED. 기존 가입 세션 만료 정책을 따른다.")
    @Parameter(name="X-XSRF-TOKEN",in=ParameterIn.HEADER,required=true,description="GET /api/auth/csrf 응답 token")
    @ApiResponse(responseCode="200",description="시연용 등록증 준비 완료. 기존 전화번호 인증으로 진행",content=@Content(mediaType="application/json",schema=@Schema(implementation=TemporaryRegistrationDemoResponse.class)))
    public ResponseEntity<TemporaryRegistrationDemoResponse> prepare(@Parameter(hidden=true) @CookieValue(name=SocialLoginCookie.NAME,required=false) String token) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL,"no-store").body(demo.prepare(token));
    }

    public record Availability(@Schema(description="현재 가입 세션이 시연 대상인지",requiredMode=Schema.RequiredMode.REQUIRED) boolean available) {}
}
