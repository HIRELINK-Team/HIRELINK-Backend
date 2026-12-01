package com.hirelink.domain.student.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "채용 유학생의 최신 최종 등록 서류 현황. 유효 배지 여부와 별개이다.")
public record EmployerStudentDocumentsResponse(
		@Schema(description = "채용 완료 이력 ID", example = "1") Long matchId,
		@Schema(description = "서류 종류 수", example = "4") int totalCount,
		@Schema(description = "최종 등록된 서류 수. 등록증 만료 여부와 관계없이 집계", example = "2") int registeredCount,
		@Schema(description = "registration, enrollment, transcript, topik 순서의 4개 항목") List<Document> documents) {

	@Schema(name = "EmployerStudentDocumentStatus", description = "미등록이면 registeredAt과 expiresOn은 null")
	public record Document(
			@Schema(allowableValues = {"registration", "enrollment", "transcript", "topik"}) String kind,
			@Schema(description = "미확정 OCR 결과를 제외한 최종 등록 여부") boolean registered,
			@Schema(description = "최신 최종 등록 시각(UTC). 발급일이 아님", nullable = true) Instant registeredAt,
			@Schema(description = "registration의 최종 확정 체류 만료일. 다른 종류는 null", nullable = true) LocalDate expiresOn,
			@Schema(description = "기존 원본 API 호출 가능 여부. 등록증 원본은 보관하지 않으므로 항상 false. 저장소 장애 여부는 포함하지 않음") boolean originalAvailable) { }
}
