package com.hirelink.domain.student.controller;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Positive;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.hirelink.domain.student.dto.StudentWorkingConditionsResponse;
import com.hirelink.domain.student.service.EmployerStudentWorkingConditionsService;
import com.hirelink.global.exception.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Employer Student Working Conditions", description = "채용한 유학생의 예상 근무시간 기준")
public class EmployerStudentWorkingConditionsController {
    private final EmployerStudentWorkingConditionsService service;

    public EmployerStudentWorkingConditionsController(EmployerStudentWorkingConditionsService service) {
        this.service = service;
    }

    @GetMapping(value = "/api/employers/me/matches/{matchId}/working-conditions", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "채용 유학생 근로자격 분석 조회", description = "로그인한 사업주가 소유한 삭제되지 않은 채용 완료 매칭으로만 조회한다. 학생의 현재 유효한 배지가 필요하며, 기존 유학생 본인 조회와 같은 최종 등록 서류·최신 적용 인증대학 기준으로 계산·저장한다. 미확정 OCR 값이나 지원 당시 스냅샷은 사용하지 않는다. 학생 탈퇴 신청 후 정확히 30일 전까지는 기존 서류 열람 정책을 적용하며, 기한 경과·최종 탈퇴 시 차단한다. 실제 시간제취업 허가 완료 또는 현재 학적 상태를 뜻하지 않는다. 지원·제안·채용 상태는 변경하지 않는다.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "유학생 본인 조회와 동일한 분석 구조", content = @Content(
            mediaType = "application/json", schema = @Schema(implementation = StudentWorkingConditionsResponse.class),
            examples = @ExampleObject(name = "학사 3학년 TOPIK 4급 인증대학 예시", value = """
                {
                  "basicInformation": {
                    "visaCode": "D-2-2", "studyProgram": "BACHELOR", "gradeLevel": 3,
                    "universityName": "숭실대학교", "campusName": null, "topikLevel": 4,
                    "previousSemesterGpa": 3.99
                  },
                  "calculatedOn": "2026-12-02", "accreditationEffectiveFrom": "2026-11-23",
                  "estimate": {
                    "requiredTopikLevel": 4, "topikRequirementMet": true, "accreditedUniversity": true,
                    "excellentGrades": false, "excellentKorean": false, "additionalWeekdayHours": 5,
                    "combinedWeeklyLimitHours": null,
                    "termWeekdays": {"type": "WEEKDAY_LIMIT", "hours": 30},
                    "weekendsAndHolidays": {"type": "NO_TIME_CAP", "hours": null},
                    "vacations": {"type": "NO_TIME_CAP", "hours": null}
                  },
                  "notice": "예상 근무시간 기준입니다. 시간제취업 허가 완료를 의미하지 않으며, 실제 허용 시간은 출입국의 허가 결과를 확인해야 합니다."
                }
                """))),
        @ApiResponse(responseCode = "400", description = "INVALID_INPUT: 양수가 아닌 matchId", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "401", description = "UNAUTHORIZED: 로그인 필요", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "403", description = "FORBIDDEN: 사업주가 아님·다른 사업주의 매칭·학생 탈퇴 복구 기한 경과·최종 탈퇴. WITHDRAWN_ACCOUNT: 탈퇴한 사업주. ACTIVE_BADGE_REQUIRED: 현재 유효한 배지 없음", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "404", description = "EMPLOYMENT_MATCH_NOT_FOUND: 없거나 삭제된 매칭", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "409", description = "WORKING_CONDITIONS_DATA_INCOMPLETE: 최종 서류값 누락 또는 과정·세부 비자 불일치", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "503", description = "ACCREDITED_UNIVERSITY_LIST_UNAVAILABLE: 적용 인증대학 목록 없음 또는 불완전", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))})
    public ResponseEntity<StudentWorkingConditionsResponse> current(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Positive @Parameter(description = "본인 채용 완료 이력의 matchId. 학생 ID나 지원 ID가 아님") Long matchId,
            HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(service.current(Long.valueOf(jwt.getSubject()), matchId));
    }
}
