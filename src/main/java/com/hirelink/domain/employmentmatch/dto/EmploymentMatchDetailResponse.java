package com.hirelink.domain.employmentmatch.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "채용 완료 상세 정보")
public record EmploymentMatchDetailResponse(
		@Schema(description = "채용 완료 ID", example = "501", requiredMode = Schema.RequiredMode.REQUIRED)
		Long matchId,
		@Schema(description = "지원 ID", example = "201", requiredMode = Schema.RequiredMode.REQUIRED)
		Long applicationId,
		@Schema(description = "채용 제안 ID", example = "401", requiredMode = Schema.RequiredMode.REQUIRED)
		Long offerId,
		@Schema(description = "채용공고 ID", example = "301", requiredMode = Schema.RequiredMode.REQUIRED)
		Long jobPostingId,
		@Schema(description = "채용공고 제목", example = "카페 주말 스태프", requiredMode = Schema.RequiredMode.REQUIRED)
		String jobTitle,
		@Schema(description = "사업장 이름", example = "하이어링크 카페", requiredMode = Schema.RequiredMode.REQUIRED)
		String workplaceName,
		@Schema(description = "사업장 주소", example = "서울특별시 중구 세종대로 1", requiredMode = Schema.RequiredMode.REQUIRED)
		String workplaceAddress,
		@Schema(description = "급여 유형", example = "HOURLY", requiredMode = Schema.RequiredMode.REQUIRED)
		String wageType,
		@Schema(description = "급여 금액(원)", example = "12000", requiredMode = Schema.RequiredMode.REQUIRED)
		Integer wageAmount,
		@Schema(description = "근무시간 목록", requiredMode = Schema.RequiredMode.REQUIRED)
		List<WorkTime> workTimes,
		@Schema(description = "희망 근무 시작일. 사업주 조회에서 studentDataMasked=true이면 null", example = "2026-12-01", nullable = true)
		LocalDate desiredStartDate,
		@Schema(description = "채용 완료 시각", example = "2026-11-14T05:00:00Z", requiredMode = Schema.RequiredMode.REQUIRED)
		Instant matchedAt,
		@Schema(description = "탈퇴 유학생 개인정보 마스킹 여부. 유학생 본인 조회는 false", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
		boolean studentDataMasked,
		@Schema(description = "조회자 상대방의 연락처. 사업주 조회에서 studentDataMasked=true이면 null", nullable = true)
		Contact contact,
		@Schema(description = "유학생 정보. 유학생 본인 조회 또는 studentDataMasked=true이면 null", nullable = true)
		Student student) {

	@Schema(description = "요일별 근무시간")
	public record WorkTime(
			@Schema(description = "요일", example = "SAT", allowableValues = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"}, requiredMode = Schema.RequiredMode.REQUIRED)
			String dayOfWeek,
			@Schema(description = "근무 시작 시각", example = "10:00", type = "string", requiredMode = Schema.RequiredMode.REQUIRED)
			@JsonFormat(pattern = "HH:mm") LocalTime startTime,
			@Schema(description = "근무 종료 시각", example = "18:00", type = "string", requiredMode = Schema.RequiredMode.REQUIRED)
			@JsonFormat(pattern = "HH:mm") LocalTime endTime) {
	}

	@Schema(description = "채용 완료 상대방 연락처")
	public record Contact(
			@Schema(description = "상대방 이름", example = "김하이어", requiredMode = Schema.RequiredMode.REQUIRED)
			String name,
			@Schema(description = "상대방 전화번호", example = "010-0000-0000", requiredMode = Schema.RequiredMode.REQUIRED)
			String phoneNumber) {
	}

	@Schema(name = "EmploymentMatchDetailResponseStudent", description = "사업주에게 제공되는 유학생 정보")
	public record Student(
			@Schema(description = "유학생 이름", example = "김하이어", requiredMode = Schema.RequiredMode.REQUIRED)
			String name,
			@Schema(description = "프로필 이미지 임시 URL. 이미지가 없으면 null", example = "https://example.invalid/profile/sample.png", nullable = true)
			String profileImageUrl,
			@Schema(description = "프론트 기본 프로필 이미지 번호", minimum = "1", maximum = "20", example = "12", requiredMode = Schema.RequiredMode.REQUIRED)
			Integer profileImageNumber,
			@Schema(description = "국적", example = "VIETNAM", requiredMode = Schema.RequiredMode.REQUIRED)
			String nationality,
			@Schema(description = "체류 자격 코드", example = "D-2", requiredMode = Schema.RequiredMode.REQUIRED)
			String visaType,
			@Schema(description = "TOPIK 등급. 미입력 시 null", example = "4", nullable = true)
			Short topikLevel,
			@Schema(description = "서비스 가입일. 유학생 계정 생성 시각의 한국 날짜", example = "2026-11-14", type = "string", format = "date", nullable = true)
			LocalDate joinedDate,
			@Schema(description = "조회 시점 한국 날짜 기준 만 나이. 생년월일이 없으면 null", example = "24", nullable = true)
			Integer age,
			@Schema(description = "조회 시점의 하이어링크 배지 활성 여부", example = "true", requiredMode = Schema.RequiredMode.REQUIRED)
			boolean hirelinkBadgeActive) {
	}
}
