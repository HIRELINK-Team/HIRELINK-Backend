# 사업주 채용 유학생 서류 현황 조회

`GET /api/employers/me/matches/{matchId}/student-documents`

사업주 Bearer 토큰과 채용 완료 이력의 `matchId`로 호출한다. 학생 ID, 지원 ID, 공고 ID를 넣지 않는다. 학생 본인용 `/api/students/me/...` API를 사업주 토큰으로 호출하지 않는다.

## 응답과 화면 연결

```json
{
  "matchId": 1,
  "totalCount": 4,
  "registeredCount": 2,
  "documents": [
    {"kind": "registration", "registered": true, "registeredAt": "2026-12-02T01:00:00Z", "expiresOn": "2027-04-30", "originalAvailable": false},
    {"kind": "enrollment", "registered": true, "registeredAt": "2026-12-02T01:10:00Z", "expiresOn": null, "originalAvailable": true},
    {"kind": "transcript", "registered": false, "registeredAt": null, "expiresOn": null, "originalAvailable": false},
    {"kind": "topik", "registered": false, "registeredAt": null, "expiresOn": null, "originalAvailable": false}
  ]
}
```

| 화면 | 사용할 값 |
| --- | --- |
| 4개 중 2개 등록 | `totalCount`, `registeredCount` |
| 서류명 | `kind`: registration=외국인등록증, enrollment=재학증명서, transcript=성적증명서, topik=TOPIK 성적증명서 |
| 제출/등록일 | `registeredAt`을 한국 시간으로 변환하여 표시. 서류 발급일이 아닌 최신 최종 등록 시각 |
| 외국인등록증 만료일 | registration 항목의 `expiresOn`: 갱신을 최종 확정했다면 갱신된 체류 만료일 |
| 미등록 | `registered=false`. 등록일과 만료일은 null |
| 원본 보기 버튼 | `originalAvailable=true`일 때 기존 원본 API 호출 |

4종 항목은 위 순서대로 항상 반환된다. 미확정 OCR·갱신 초안 및 삭제된 학업 서류는 등록으로 세지 않는다. 재업로드 중에는 기존 최종 확정 서류가 유지되며, 확정 후 다시 조회하면 새 등록일이 나온다. **만료된 등록증도 최종 등록 이력이 있으면 registered=true**다. 따라서 등록 개수는 유효 배지 여부나 학생 서류 완성률과 같지 않을 수 있다. 배지·분석 가능 여부를 이 개수로 추측하지 않는다.

## 원본 열람 및 분석

- `GET /api/employers/me/matches/{matchId}/student-documents/{kind}`: enrollment/transcript/topik의 기존 최종 원본 파일. Bearer 인증으로 받은 파일을 프론트에서 팝업/확대 표시한다.
- 외국인등록증 원본은 보관하지 않으므로 registration의 `originalAvailable`은 항상 false이다.
- `originalAvailable`은 최종 파일 참조 및 소유 경로에 따른 호출 가능 여부이며 저장소의 실제 정상 응답을 보장하지 않는다. 원본 API의 404/502도 처리한다.
- [근로자격 분석 API](employer-student-working-conditions.md)는 별도로 호출하며 **유효한 배지가 필요**하다. 서류 현황과 원본 열람에는 배지가 필요하지 않다.
- 현황 API는 파일 자체·저장소 경로·등록번호·학생 개인정보·OCR 확인 ID를 반환하지 않는다. 원본을 내려받거나 OCR을 다시 실행하지 않는다.

## 권한과 오류

기존 원본 열람과 동일하게 로그인한 사업주 본인의 삭제되지 않은 채용 완료 매칭만 허용한다. 단순 지원·제안 수락 대기 상태는 해당하지 않는다. 탈퇴한 사업주는 조회할 수 없다. 학생은 복구 가능한 탈퇴 유예 기간에는 조회 가능하지만, 최종 탈퇴했거나 탈퇴 신청 후 정확히 30일이 지난 시각부터는 차단된다. 원본 열람과 학생 본인 API의 정책을 변경하지 않는다.

| HTTP / code | 의미 |
| --- | --- |
| 200 | 등록 서류가 0개여도 현황 반환 |
| 400 `INVALID_INPUT` | 올바르지 않은 matchId |
| 401 `UNAUTHORIZED` | 인증 필요 |
| 403 `FORBIDDEN` / `WITHDRAWN_ACCOUNT` | 다른 사업주의 매칭, 역할 또는 탈퇴로 인한 권한 없음 |
| 404 `EMPLOYMENT_MATCH_NOT_FOUND` | 없거나 삭제된 채용 완료 이력 |

`Cache-Control: no-store`. 기존 학생 서류 데이터/최종 등록 기준을 재사용하며 새로운 DB 테이블이나 컬럼은 추가하지 않는다. 기존 학생 API 응답도 유지한다.
