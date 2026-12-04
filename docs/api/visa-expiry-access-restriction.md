# 체류기간 만료 후 채용 기능 이용 제한

최종 인증된 `student_registration_verification.stay_expires_on`을 기준으로 한국 날짜를 계산한다.
만료일 당일까지 유효하고 다음 날부터 30일간 유예한다. `만료일 + 30일`은 유예 마지막
날이며 그 다음 날 00시부터 제한한다. 예를 들어 12월 1일 만료는 12월 2일~31일이
유예기간이고 1월 1일부터 제한한다.

배지 상태는 별도 정책이다. 배지는 만료일 다음 날부터 `active=false`이고 과거 `issuedAt`은
유지한다. 따라서 배지가 비활성이어도 채용 기능 유예기간 중이면 아래 기능을 이용할 수 있다.
D-2 외 체류자격 제한은 [D-2 외 체류자격 채용 기능 이용 제한](non-d2-hiring-access-restriction.md)의
별도 오류 코드와 판정 기준을 사용한다.

## 제한 API

| API | 제한 동작 |
| --- | --- |
| `POST /api/recommendations` | 최초 추천 생성 차단 |
| `POST /api/recommendations/refresh` | 수동 추천 갱신 차단 |
| `GET /api/recommendations` | 목록 조회 및 24시간 자동 갱신 차단 |
| `GET /api/recommendations/{id}` | 상세 조회 차단 |
| `POST /api/applications` | 신규 지원 차단 |
| `POST /api/applications/{applicationId}/offers` | 지원 대상 유학생 기준으로 신규 제안 차단 |
| `PATCH /api/offers/{offerId}/accept` | 유학생의 기존 제안 수락 차단 |

제한 응답은 `403`이며 기존 오류 형식을 사용한다.

```json
{
  "code": "VISA_EXPIRY_ACCESS_RESTRICTED",
  "message": "체류기간 갱신이 필요합니다. 유효한 등록증 정보를 갱신한 후 다시 이용해주세요."
}
```

지원·제안·채용 완료 내역 조회, 지원 취소, 제안 거절 및 기존 24시간 응답 기한 만료는
허용한다. 체류기간 만료만으로 기존 상태를 변경하거나 종료하지 않는다. 등록증 OCR 초안,
뒷면 확인, PDF 확인 및 실패 단계는 확정 만료일을 바꾸지 않으므로 제한을 해제하지 않는다.
갱신 최종 확인이 성공해 확정 만료일이 저장되면 다음 요청부터 새 날짜로 즉시 재판정한다.

가입 등록증 인증 기록이 없는 기존 계정은 이번 정책으로 추가 차단하지 않는다. 온보딩
미완료와 탈퇴 계정은 기존 오류와 처리 순서를 유지한다. `GET /api/students/me/working-conditions`의
`ACTIVE_BADGE_REQUIRED` 정책도 변경하지 않는다.
