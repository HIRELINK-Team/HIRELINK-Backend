# 사업주 채용 유학생 근로자격 분석 조회

`GET /api/employers/me/matches/{matchId}/working-conditions`

사업주 Bearer 토큰과 **채용 완료 이력의 matchId**로 호출한다. 학생 ID·지원 ID·공고 ID를 넣지 않는다. 요청 본문은 없다.

## 접근 조건

- 로그인한 사업주가 해당 매칭의 공고 소유자여야 한다.
- 매칭이 삭제되지 않았고 학생에게 현재 유효한 HIRELINK 배지가 있어야 한다. 과거 발급 이력만으로 허용하지 않는다.
- 외국인등록증 인증·체류기간과 재학·성적·TOPIK 최종 등록 상태는 기존 배지 서비스로 검사한다.
- 지원 중이거나 제안 수락 대기 중이라 채용 완료 매칭이 없으면 조회할 수 없다.
- 탈퇴한 사업주는 이용할 수 없다. 학생의 탈퇴 처리는 기존 사업주 증명서 원본 열람과 같다. 복구 가능 기간에는 유효한 배지가 있을 때 허용하고, 정확히 신청 후 30일이 지난 시각부터 또는 최종 탈퇴 시 차단한다.

## 응답과 프론트 연결

200 응답은 [유학생 본인 근무 가능 조건 조회](student-working-conditions.md)의 `StudentWorkingConditionsResponse`와 동일하다. 같은 최종 서류와 인증대학 기준을 사용하며 별도 계산식을 만들지 않는다. 조회 시 기존 프로필의 계산 결과를 갱신한다. 지원·제안·채용 상태는 변경하지 않는다.

| 표시 내용 | 응답 필드 |
| --- | --- |
| 비자·학업과정·학년 | `basicInformation.visaCode`, `studyProgram`, `gradeLevel` |
| 대학·캠퍼스 | `basicInformation.universityName`, `campusName` (캠퍼스 없으면 대학만 표시) |
| TOPIK·최종 등록 성적 | `basicInformation.topikLevel`, `previousSemesterGpa` |
| 학기 중 주중 한도 | `estimate.termWeekdays` |
| 주말·공휴일 기준 | `estimate.weekendsAndHolidays` |
| 방학 기준 | `estimate.vacations` |
| 공통 주당 한도 | `estimate.combinedWeeklyLimitHours` |
| 분석 기준일 | `calculatedOn`, `accreditationEffectiveFrom` |
| 예상 기준 안내 | `notice` |

`WEEKDAY_LIMIT`은 `hours`를 표시하고, `SHARED_WEEKLY_LIMIT`이면 `combinedWeeklyLimitHours`를 사용한다. `NO_TIME_CAP`의 null은 0시간이 아니다. 기간별 한도를 합산하지 않는다. 기간별 기준이 내려오는 것이며 학생이 현재 학기 중인지·휴학 중인지를 의미하는 상태 필드는 없다.

사업주 상세의 `CAN_OPEN_WORK_ELIGIBILITY_ANALYSIS = false` 고정 차단을 API 호출로 교체하고 성공 응답으로 분석 화면을 표시한다. 사업주 토큰으로 `/api/students/me/working-conditions`를 호출하지 않는다. 캐시는 `no-store`이며 화면 재진입 시 현재 결과를 조회한다.

이 응답에는 서류 원본·저장소 URL·등록번호·학생 전화번호가 없다. 기존 채용 상세의 프로필/공고와 이 응답의 분석 결과를 조합한다. 서류 목록·등록일은 [사업주 서류 현황 API](employer-student-documents.md), 원본 열람은 기존 `GET /api/employers/me/matches/{matchId}/student-documents/{kind}`를 사용한다.

## 오류 처리

| HTTP / code | 프론트 처리 |
| --- | --- |
| 400 `INVALID_INPUT` | 올바른 양수 matchId로 호출 |
| 401 `UNAUTHORIZED` | 로그인 상태 확인 |
| 403 `ACTIVE_BADGE_REQUIRED` | 현재 서류·배지 조건을 충족하지 않아 분석을 볼 수 없다고 안내 |
| 403 `FORBIDDEN` / `WITHDRAWN_ACCOUNT` | 열람 권한이 없다고 안내 |
| 404 `EMPLOYMENT_MATCH_NOT_FOUND` | 존재하지 않거나 삭제된 채용 이력 안내 |
| 409 `WORKING_CONDITIONS_DATA_INCOMPLETE` | 학업과정·최종 서류 정보 확인 필요 안내. 0시간으로 표시하지 않음 |
| 503 `ACCREDITED_UNIVERSITY_LIST_UNAVAILABLE` | 분석 기준 조회 실패 안내 및 재시도 |

Swagger에 성공 스키마와 예시를 제공한다. 기존 학생 API·채용 상세 응답 계약과 DB 스키마는 변경하지 않는다. CI 통합 테스트에서 권한, 현재 배지, 학생 탈퇴 기한, 최신 최종 서류 반영, 학생 본인 API와 동일 결과, 기존 채용 데이터 보존을 검증한다.
