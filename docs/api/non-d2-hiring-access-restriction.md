# D-2 외 체류자격 채용 기능 이용 제한

최종 확정된 `student_registration_verification.visa_code`가 정확히 `D-2`가 아니면 즉시 새로운
채용 활동을 제한한다. 이 값은 등록증 원문 체류자격이며, 유학생 프로필의 `D-2-2` 같은 학업과정별
표시 코드는 판정에 사용하지 않는다. 등록증 갱신의 앞면 OCR 초안, 뒷면 확인, 체류기간 PDF 확인 및
실패 결과도 판정에 사용하지 않는다. `POST /api/students/me/registration-renewals/{renewalId}/confirm`
성공으로 최종 값이 저장된 다음 요청부터 제한하거나 해제한다.

등록증 인증 기록이 없는 기존 회원과 시연용 계정은 기존 동작을 유지한다. 배지의 `active` 값은 이
정책의 입력이 아니다. D-2 체류기간 만료 제한은
[체류기간 만료 후 채용 기능 이용 제한](visa-expiry-access-restriction.md)의 만료일 이후 30일 유예
기준을 별도로 적용한다.

## 제한 API

| API | 제한 동작 |
| --- | --- |
| `POST /api/recommendations` | 최초 추천 생성 차단 |
| `POST /api/recommendations/refresh` | 수동 추천 갱신 차단 |
| `GET /api/recommendations` | 목록 조회 차단. 판정을 24시간 자동 갱신보다 먼저 실행해 새 배치를 만들지 않음 |
| `GET /api/recommendations/{id}` | 상세 조회 차단 |
| `POST /api/applications` | 신규 지원 차단 |
| `POST /api/applications/{applicationId}/offers` | 로그인한 사업주가 아니라 제안 대상 유학생의 최종 체류자격으로 차단 |
| `PATCH /api/offers/{offerId}/accept` | 유학생의 기존 제안 수락 차단 |

제한 응답은 `403`이며 기존 오류 형식을 사용한다.

```json
{
  "code": "NON_D2_HIRING_ACCESS_RESTRICTED",
  "message": "D-2 외 체류자격에서는 추천·지원·채용 제안 기능을 이용할 수 없습니다."
}
```

기존 지원·제안·채용 완료 내역 조회, 지원 취소, 제안 거절과 기존 24시간 응답 기한 만료는
허용한다. D-2 외 체류자격 최종 확정만으로 기존 건의 상태를 변경하거나 종료하지 않는다. 유효한
D-2 등록증을 다시 최종 확정하면 다음 요청부터 이 제한은 해제되며, D-2 체류기간 만료 제한은 새로
확정된 만료일을 기준으로 독립적으로 판정한다.
