# 유학생 가입 등록증 OCR · 진위 확인

## 이번 범위

- 계정 생성 전 등록증 앞면 · 뒷면 OCR, APICK 기재 정보 일치 확인, 필요한 체류기간 PDF의 등록번호 일치 · 만료일 확인
- 기존 PaddleOCR 서버를 확장하며 별도 OCR 모델 · 의존성을 추가하지 않는다.
- 활성화된 유학생 소셜 휴대전화 가입의 선행 인증 검사와 회원 정보 이전을 포함한다. 이후 입력은 [온보딩 일괄 저장 · 상태 조회 API](student-onboarding.md)를 사용한다.
- `REGISTRATION_VERIFICATION_ENABLED=true`인 유학생 소셜 가입은 휴대전화 인증 요청 · 확인 API에서 선행 검증을 필수 검사한다. false인 기존 소셜 가입 · 사업주 · LOCAL 가입에는 적용하지 않는다. 전체 새 가입 흐름 공개는 서버 환경변수 설정, 프론트 연동 및 실제 OCR · APICK · PDF · SMS 흐름 확인 후 진행한다.

## 프론트 연결

### OCR 항목명과 카드 표기

- 전체 이미지의 글자를 PaddleOCR로 읽고 항목명을 기준으로 값을 추출한다. 고정 좌표나 특정 샘플 이미지에 대한 성공 처리는 사용하지 않는다.
- 국적 항목은 `국적`, `국적/지역`, `국가 / 지역`, `Nationality`, `Country/Region`을 지원한다. 항목명에 공백이 있거나 한·영 항목명이 같은 줄 또는 다음 줄에 병기된 경우도 처리한다.
- 등록번호는 `외국인등록번호`, `등록번호`, `Registration No.`, `Registration Number` 항목의 값에서만 읽는다. 문서 다른 위치의 숫자로 대체하지 않는다. 기존 13자리 및 뒷자리 첫 숫자 5~8 조건, 누락·마스킹·서로 다른 후보 거절을 유지한다.
- 체류자격은 `Status` 표기와 `유학(D-2)`, `영주(F-5)`처럼 설명 뒤 괄호 안의 코드도 읽는다. 여러 코드가 섞여 있거나 괄호가 닫히지 않은 값은 거절한다.
- OCR 문서 제목은 `외국인등록증`, `Residence Card`, `Alien Registration Card` 외에 `영주증`, `Permanent Resident Card`도 인식한다. 이는 추출 지원 범위이며 신규 가입의 D-2 제한, 국적·등록번호 검증 및 APICK 진위 확인을 변경하지 않는다. 가상 국적·번호 또는 F-5 샘플이 일반 유학생 가입에 성공한다는 의미가 아니다.
- 뒷면은 `영주증 유효기간`, `Card Expires`도 만료일 항목으로 읽는다. 체류지의 신고일은 만료일로 사용하지 않는다.
- 일련번호는 기존 숫자 11자리와 `1-023-111-1111` 형태의 1-3-3-4자리 표기를 지원한다. 허용된 구분자와 공백을 제거하여 API에는 기존처럼 숫자 11자리로 전달한다. 다른 자리수·구분 형태·문자 혼입은 거절한다.
- 요청·응답 필드는 변경하지 않는다. 날짜는 기존 `YYYY.MM.DD`, `YYYY-MM-DD`, `YYYY/MM/DD` 형식을 유지한다. 실제 이미지의 OCR 정확도는 항목 추출 테스트와 별도 확인이 필요하다.

### 업로드 순서

전체 화면 순서와 API 연결은 [온보딩 화면별 연결표](student-onboarding.md#화면별-api-연결)를 참고한다. 아래에서 재촬영은 촬영 또는 앨범 이미지 재선택·업로드를 포함한다.

1. 기존 소셜 인증으로 `socialSignup` 쿠키를 받는다. 계정은 아직 생성되지 않는다.
2. `GET /api/auth/social/terms`에서 약관을 조회한다. 기능이 활성화된 유학생에게는 필수 `고유식별정보 수집·이용` 항목이 추가된다. 사업주 또는 기능 비활성 상태에는 기존 약관 목록을 유지한다. ID는 응답값을 사용한다.
3. 확정된 약관 본문을 표시하고 별도 체크박스로 동의를 받는다. `PUT /api/auth/social/terms`에 다른 필수 약관과 함께 저장한다. 기존 동의 시각 보존 정책을 따른다. 동의 문서 · 번역은 프론트에서 제공하며 DB의 항목명만으로 법적 요건을 갖췄다고 간주하지 않는다.
4. 카메라로 촬영하거나 앨범에서 선택한 앞면 이미지를 `POST /api/auth/social/registration/front`로 보낸다. 응답을 확인하고 틀리면 다시 촬영하거나 사진을 다시 선택한다. 값을 직접 수정하는 API는 없다.
5. 카메라로 촬영하거나 앨범에서 선택한 뒷면 이미지를 `POST /api/auth/social/registration/back`로 보낸다. 서버가 보관한 앞면 값과 뒷면 OCR 값으로 APICK을 호출한다.
6. 뒷면 응답의 `requiresStayDocument=true`이면 `POST /api/auth/social/registration/stay-document`로 PDF를 확인한다. 카드만으로 완료하거나 PDF로 완료한 경우 모두 같은 응답 형식의 `serialNumber`와 `stayExpiresOn`을 확인 화면에 사용한다. PDF를 쓰는 사람도 카드 앞면·뒷면을 먼저 제출해야 한다. 이 응답은 계정 생성 · 온보딩 완료가 아니다.

두 POST는 `multipart/form-data`이며 **`registrationFile` 파일 파트 한 개만** 허용한다. JPG/PNG/WEBP, 파일 최대 5MB, 전체 요청 최대 6MB다. PDF · 추가 파일 · 폼 필드는 거절한다. 파일 이름을 경로로 사용하거나 원본 이미지를 저장하지 않는다. 프론트는 카메라 촬영과 앨범 사진 선택을 모두 제공한다. 두 방식은 같은 업로드 API를 사용하며 서버는 이미지의 촬영·앨범 출처를 구분하지 않는다. 촬영·선택 UI와 기기 권한은 프론트에서 처리한다.

쿠키와 `GET /api/auth/csrf`에서 받은 `X-XSRF-TOKEN` 헤더를 함께 보낸다. Bearer 토큰은 이 API의 인증 수단이 아니며 전달해도 CSRF를 우회하지 않는다. 응답은 `Cache-Control: no-store`로 취급하고 원문을 브라우저 영구 저장소 · 분석 도구에 기록하지 않는다.

앞면 응답 예시 (가상 데이터):

```json
{
  "name": "TEST STUDENT",
  "nationalityCode": "VN",
  "visaCode": "D-2",
  "registrationNumber": "000101-5000000",
  "issueDate": "2020-01-01",
  "signupExpiresAt": "2026-11-20T10:30:00Z"
}
```

앞면 응답의 `maskedRegistrationNumber`는 제거하고 `registrationNumber`로 교체한다. 새 값은 숫자 6자리 + 하이픈 + 숫자 7자리인 14자 문자열이며 선행 0을 유지한다. 기존 클라이언트는 응답 키 매핑을 변경해야 한다. 하이픈 없는 13자리 숫자는 서버 내부 OCR·진위 확인·암호화 저장 형식이며, 화면에는 위 응답값을 그대로 표시한다. 나머지 응답 필드와 요청 형식은 유지한다.

프론트는 확인용 원문을 화면 상태에서만 사용하고 화면 이탈·가입 인증 완료·세션 만료 시 정리해야 한다. 재촬영을 시작하거나 실패하면 이전 결과도 화면에서 제거한다. 브라우저 영구 저장소·분석 이벤트·콘솔 로그에 번호를 기록하지 않는다. 이는 프론트 연동 요구사항이며 이 백엔드 변경으로 프론트 구현·QA가 완료되는 것은 아니다.

뒷면 · PDF 공통 응답은 `RegistrationVerificationResponse`이며 아래 6개 필드를 모두 반환한다. 기존 뒷면 응답에는 `serialNumber`·`stayDocumentVerified`가, 기존 PDF 응답에는 `serialNumber`·`cardVerified`·`requiresStayDocument`가 추가된다. 프론트는 두 API에 같은 응답 모델을 사용한다.

| 필드 | 의미 |
| --- | --- |
| `serialNumber` | 항상 카드 뒷면에서 읽은 11자리 문자열. 선행 0을 유지한다. 2011-01-01 이전 발급 카드에 일련번호가 없으면 명시적 `null` |
| `stayExpiresOn` | 뒷면 응답은 카드의 최신 만료일, PDF 성공 응답은 PDF로 확인한 유효한 만료일 |
| `cardVerified` | APICK 기재 정보 일치 확인 완료. 두 성공 응답에서 `true` |
| `stayDocumentVerified` | 뒷면 응답은 `false`, PDF 성공 응답은 `true` |
| `requiresStayDocument` | 카드 만료일이 한국 날짜 기준 지났으면 `true`. 카드 만료 당일 및 PDF 성공 응답은 `false` |
| `signupExpiresAt` | 기존 가입 세션 만료 시각. 요청으로 연장하지 않음 |

허가일자·신고일·외국인등록번호는 두 확인 응답에 넣지 않는다. `requiresStayDocument=true`인 뒷면 응답의 만료일은 아직 유효기간 확인을 완료하지 않은 카드 값이므로 PDF 결과로 교체해야 한다. PDF에서 일련번호를 추출하거나 클라이언트가 직접 전달하지 않는다.

카드만으로 확인한 뒷면 응답 예시:

```json
{
  "serialNumber": "00000000001",
  "cardVerified": true,
  "stayDocumentVerified": false,
  "stayExpiresOn": "2026-11-20",
  "requiresStayDocument": false,
  "signupExpiresAt": "2026-11-20T10:30:00Z"
}
```

## 판정과 재촬영

- 앞면: 이름 · 국적 · 체류자격 · 등록번호 · 발급일이 명확해야 한다. 국가 코드는 ISO 코드와 Java의 영문 · 한글 국가명으로 변환한다. 변환 불가 · 상충하는 값은 재촬영 대상이다. 등록증에서는 체류자격 `D-2`를 확인한다. 학업과정별 세부 코드는 OCR로 추출하지 않는다.
- 뒷면: 명시된 체류 만료일 또는 허가일 · 만료일 표를 인식한다. 표는 **가장 최근 허가일의 행**을 사용하며 같은 허가일에 상충하는 만료일이 있으면 실패한다. 발급일 · 주소 변경일 등에서 아무 날짜나 가져오지 않는다. 표의 여러 열을 구별하지 못하면 실패한다.
- 2011-01-01 이전 발급 카드만 일련번호 없이 진위 확인할 수 있다. 그 외에는 11자리 일련번호가 필요하다.
- APICK HTTP 성공 · `api.success` · 과금 여부만으로 통과시키지 않는다. 오류가 없고 `data.success=1`, `data.result=1`일 때만 성공이다. 불일치 0은 422, 미확정 · 시간 초과 · 잘못된 응답은 502다. 자동 재시도는 하지 않는다.
- 카드 기재 정보의 일치 확인이며 실물 위변조 · 얼굴 대조 · PDF 진위 · 최신 체류 상태까지 확인하는 것은 아니다.
- 날짜는 `Asia/Seoul` 기준이다. 만료일 당일은 유효하고 다음 날부터 PDF가 필요하다.
- 정상 파일 형식으로 앞면 처리를 시작하면 이전 앞면 · 뒷면 · 진위 · PDF 결과를 무효화한다. OCR 실패도 이전 결과를 되살리지 않는다. 뒷면 재시도도 이전 뒷면 · 진위 결과를 무효화한다. 파일 형식 · 크기 오류처럼 인식 시작 전 거절된 요청은 기존 결과를 유지한다.
- APICK 확인 성공 시 발급일자를 제거한다. PDF가 필요하지 않으면 등록번호도 제거하고 일련번호는 응답에만 사용한다. 성공 후 뒷면 재촬영은 앞면부터 진행한다. PDF가 필요하면 동일인 확인용 등록번호와 응답 연결용 카드 일련번호를 기존 `front_payload`에 AES-256-GCM으로 암호화 보관한다. 구형 카드의 일련번호 없음은 payload에도 명시적 `null`로 저장한다. 새 컬럼이나 Flyway 마이그레이션은 추가하지 않는다.

## 체류기간 PDF 확인

`POST /api/auth/social/registration/stay-document`는 같은 가입 쿠키 · CSRF · 별도 필수 동의를 사용한다. `multipart/form-data`의 `stayDocument` 파일 한 개만 받는다. PDF 최대 5MB · 3쪽, 전체 요청 6MB이며 폼으로 등록번호나 날짜를 직접 전달할 수 없다. MIME과 PDF 시그니처를 검사하고 손상 · 읽을 수 없는 암호화 파일 · 초과 페이지는 422로 거절한다. 원본은 메모리에서만 처리한다.

선행 APICK 확인이 완료되고 카드 만료일이 한국 날짜 기준 지난 경우에만 제출한다. 카드 만료일 당일은 PDF가 필요하지 않다. PDF의 대상자 등록번호 전체가 앞면과 일치해야 하며 가림 번호는 성공 처리하지 않는다. PDF 만료일 당일까지 유효하고, 날짜 범위는 종료일을 사용한다. 사용자가 결과를 직접 수정하는 기능은 없다.

```json
{
  "serialNumber": "00000000001",
  "cardVerified": true,
  "stayDocumentVerified": true,
  "stayExpiresOn": "2027-07-27",
  "requiresStayDocument": false,
  "signupExpiresAt": "2026-11-20T10:30:00Z"
}
```

실패 시 화면의 ‘다시 촬영’ 버튼은 PDF를 다시 선택 · 업로드하는 동작이다. 실패한 PDF로 확인 완료 상태가 생기지 않는다. 실패 후에는 암호화된 등록번호와 카드 일련번호를 유지하여 같은 세션에서 PDF만 다시 제출할 수 있다. PDF 성공 응답은 카드 일련번호와 PDF 만료일을 반환하며, 저장 payload에서는 등록번호·발급일자·일련번호를 제거한다. 성공 후 다시 확인하려면 앞면부터 시작해야 한다. 앞면 재촬영은 이전 일련번호·카드·PDF 결과를 모두 무효화하므로 서로 다른 촬영 결과가 섞이지 않는다.

배포 전 버전에서 카드 확인을 끝내고 PDF를 기다리던 세션에는 카드 일련번호가 없다. 이를 구형 카드의 명시적 `null`과 구별하여 PDF OCR 호출 전에 `409 REGISTRATION_FRONT_REQUIRED`로 거절한다. 이 경우 앞면부터 다시 진행한다. 완료·만료 후 원문을 다시 조회하는 API는 제공하지 않는다.

V23은 기존 임시 테이블에 `document_expires_on`, `document_verified_at`을 추가한다. 카드에서 읽은 `stay_expires_on`과 APICK 시각은 유지하고 PDF 만료일 · 확인 시각을 별도로 저장한다. 기존 세션 삭제 시 함께 삭제되며 유효시간은 연장하지 않는다. PDF 확인 성공 후 등록번호 · 발급일자 · 일련번호는 남기지 않는다. 계정 생성과 회원 정보 이전은 휴대전화 인증 확인 API에서 수행한다.

추출 기준은 [공식 별지 제139호서식](https://www.law.go.kr/flDownload.do?flSeq=152659139)의 대상자 영역이다. 현재 체류기간을 사용하고 등록일자 · 발급일 · 주소 변경일 · 체류자격 변경일 · 동거 가족 번호는 사용하지 않는다. 여러 날짜 중 최댓값을 택하지 않는다. 현재 값이 충돌하면 거절한다. 여러 쪽인 경우 각 쪽의 대상자 영역을 명확히 읽을 수 있고 번호 · 현재 만료일이 일치해야 한다. 제목 · 대상자 영역이 없는 연속 페이지나 표의 열이 혼합된 경우도 보수적으로 거절한다. 실제 발급 PDF로 레이아웃 · 인식률 검증 전 모든 양식 지원을 보장하지 않는다.

`stayDocumentVerified`는 **등록번호 일치 · 체류기간 확인**이며 문서 위변조 · 전자서명 · 발급기관 조회 검증이 아니다. PDF 처리에서 APICK을 호출하지 않는다.

| HTTP | code | 처리 |
| --- | --- | --- |
| 409 | REGISTRATION_BACK_REQUIRED | 앞면 · 뒷면 진위 확인 먼저 완료 |
| 409 | STAY_DOCUMENT_NOT_REQUIRED | 카드 만료일이 아직 지나지 않아 PDF 불필요 |
| 409 | REGISTRATION_FRONT_REQUIRED | 확인 완료 · 정보 삭제 이후에는 앞면부터 다시 시작 |
| 422 | UNREADABLE_STAY_DOCUMENT | 잘못된 문서 · 가림 번호 · 모호한 날짜 · 손상 · 페이지 초과. PDF 재선택 |
| 422 | STAY_DOCUMENT_MISMATCH | 본인의 PDF 재선택 |
| 422 | STAY_DOCUMENT_EXPIRED | 유효한 체류기간이 명시된 PDF 재선택 |

400 · 401 · 403 · 413 · 415 · 502 · 503은 기존 인증 오류 계약을 따른다. PDF의 415는 PDF 이외 형식 또는 시그니처 불일치를 의미한다.

## 소셜 휴대전화 가입 연결

기존 `POST /api/auth/social/phone-verifications`와 `POST /api/auth/social/phone-verifications/verify`의 요청 · 성공 응답 형식을 유지한다. 새 API나 클라이언트가 보낸 인증 완료 플래그는 사용하지 않는다.

등록증 기능이 활성화된 유학생은 두 API에서 서버의 임시 결과를 검사한다. APICK 확인이 필요하고 카드 만료일이 지난 경우 PDF 확인이 필요하다. PDF 만료일도 한국 날짜 기준 오늘 이상이어야 한다. 인증번호 발송 후 재촬영 · 체류기간 만료 · 필수 동의 누락이 발생하면 계정 생성을 거절한다. 전화번호 잠금 대기 후 세션 · 인증번호 만료를 다시 확인하고, 계정 저장 후에도 세션 · 체류기간을 확인하여 만료된 상태로 완료하지 않는다.

- `409 REGISTRATION_VERIFICATION_REQUIRED`: 앞면부터 진위 확인을 완료한다. 카드가 유효했던 때 등록번호를 삭제한 후 날짜가 바뀌어 만료된 경우도 앞면부터 다시 진행한다.
- `409 STAY_DOCUMENT_REQUIRED`: 카드 확인 후 필요한 PDF를 제출한다.
- `422 STAY_DOCUMENT_EXPIRED`: PDF로 확인한 체류기간도 지나 앞면부터 다시 진행한다.
- `503 REGISTRATION_VERIFICATION_UNAVAILABLE`: 임시정보 복호화 설정을 확인한다.
- 기존 400 · 401 · 403 · 409 중복 번호 · 429 · 500 오류 계약도 유지한다. 선행 검증 오류는 가입 쿠키를 삭제하지 않고, 전화번호 중복일 때만 기존 방식으로 해당 가입 정보를 정리한다.

휴대전화 인증 성공 시 인증된 이름을 `user_account.name`에 저장한다. V24의 `student_registration_verification`은 회원별 국적 · 체류자격 · 유효한 만료일 · APICK 확인 시각 · 적용한 PDF 확인 시각 · 가입 처리 시각을 보관한다. 원래 인증 시각과 약관 동의 시각을 유지한다. 등록번호 · 발급일자 · 카드 일련번호 · 암호문 · 원본 파일은 이전하지 않는다.

생년월일·거주지역·한국어 수준은 계정 생성 후 온보딩에서 입력하므로 계정 생성 시 빈값을 채워 `student_profile`을 만들지 않는다. [온보딩 일괄 저장 API](student-onboarding.md)에서 회원 연결 인증 정보를 사용한다. 계정 · 소셜 연결 · 전화번호 · 인증 결과 · 동의 · 토큰 생성과 임시 세션 삭제는 같은 트랜잭션이다. 저장 실패 시 모두 롤백한다. `201`은 계정 생성이고 `onboardingRequired=true`이며, 온보딩 완료는 이후 `POST /api/students/me/onboarding`에서 처리한다.

중복 전화번호면 기존 회원을 변경하지 않고 이번 임시 세션 · 등록증/PDF 결과만 함께 정리한다. 회원 연결 인증 정보는 회원 삭제 시 함께 삭제한다. 실제 회원 탈퇴 보관 정책 변경이나 기존 API에 대한 온보딩 접근 제한은 이번 작업에 포함하지 않는다.

## 임시 저장과 보안

Flyway V22는 `social_signup_registration`과 유학생 등록증용 약관 구분을 추가한다. 임시 행은 기존 `social_auth_session.token_hash`에 연결하고 `ON DELETE CASCADE`를 적용한다. OCR · PDF API 자체는 회원 테이블이나 프로필을 생성하지 않는다.

- 앞면 추출값 전체는 AES-256-GCM으로 암호화한다. 요청마다 12바이트 무작위 IV를 사용하고 가입 세션 해시를 AAD에 넣어 다른 세션의 암호문을 사용할 수 없게 한다.
- 키는 DB · 저장소 · 로그에 넣지 않는다. `REGISTRATION_ENCRYPTION_KEY`로 주입하고 접근권한을 제한한다. 키 미설정 · 오류 시 평문 저장으로 대체하지 않는다.
- 가입 유효시간은 기존 소셜 세션 생성부터 30분이며 OCR · 조회로 연장되지 않는다. 외부 처리가 끝날 때도 만료를 다시 검사한다. 같은 가입 요청은 기존 소셜 사용자 → 세션 잠금 순서를 따른다.
- 새 소셜 인증, 가입 시작 API의 이전 세션 폐기, 가입 완료 · 중복 번호 처리에 따른 세션 삭제 시 함께 삭제된다. 만료 세션은 기존 1분 주기 정리 작업이 삭제한다. 앱 중지 중에는 만료로 사용은 거절되지만 물리 삭제는 앱 재시작 후 이루어진다.
- 원본 이미지는 요청 메모리에서만 처리한다. 읽은 바이트 배열은 처리 후 덮어쓰지만 JVM · 프레임워크가 만든 모든 메모리 복사본의 즉시 소거를 보장하지 않는다.
- 앞면 성공 응답에서만 사용자 확인용 등록번호 전체를 HTTPS로 전달하며 `Cache-Control: no-store`를 유지한다. 프론트 복호화용 별도 암호화 프로토콜은 추가하지 않는다. 임시 DB의 AES-256-GCM 보관·인증 후 번호 삭제·세션 만료 정책과 영구 회원 정보로 번호를 이전하지 않는 정책은 그대로다.
- APICK 오류 응답에는 등록번호가 포함될 수 있어 원문 응답 · 예외 원인을 화면이나 로그에 전파하지 않는다. 오류 응답에는 번호를 넣지 않으며 앞면 응답 DTO의 `toString()`도 원문을 숨긴다.
- 운영 DB 삭제와 백업 삭제는 별개다. DB 백업/PITR의 보존기간과 복구 시 만료 데이터 정리를 운영 설정에서 확인해야 하며 이 코드가 백업 정책을 변경하지 않는다.

## 오류

| HTTP | code | 처리 |
| --- | --- | --- |
| 400 | INVALID_INPUT | 파일 파트 · 크기 외 형식 확인 |
| 400 | REQUIRED_TERMS_NOT_AGREED | 별도 고유식별정보 동의 포함 필수 약관 저장 |
| 401 | INVALID_SOCIAL_SESSION | 소셜 인증부터 다시 시작 |
| 403 | INVALID_CSRF_TOKEN / FORBIDDEN | CSRF 또는 회원 유형 확인 |
| 403 | SOCIAL_ROLE_MISMATCH / WITHDRAWN_ACCOUNT | 기존 소셜 인증 오류 처리 유지 |
| 409 | REGISTRATION_FRONT_REQUIRED | 앞면부터 재촬영 |
| 409 | SOCIAL_ACCOUNT_ALREADY_REGISTERED | 기존 계정 로그인 |
| 413 | FILE_TOO_LARGE | 파일 5MB · 전체 요청 6MB 제한 확인 |
| 415 | UNSUPPORTED_FILE_TYPE | JPG/PNG/WEBP 촬영 이미지 사용 |
| 422 | UNREADABLE_REGISTRATION / REGISTRATION_NOT_VERIFIED | 선명하게 재촬영 |
| 502 | REGISTRATION_OCR_FAILED / REGISTRATION_VERIFICATION_FAILED | 잠시 후 재시도 |
| 503 | REGISTRATION_VERIFICATION_UNAVAILABLE | 운영 설정 확인 |
| 500 | INTERNAL_SERVER_ERROR | 서버 오류 |

## 운영 활성화와 검증 한계

| 환경변수 | 설명 |
| --- | --- |
| REGISTRATION_VERIFICATION_ENABLED | 기본 false. 준비 후 true로 설정 |
| REGISTRATION_ENCRYPTION_KEY | 보안 난수 32바이트를 Base64로 인코딩한 전용 키. JWT 키와 분리 |
| REGISTRATION_PADDLE_URL | 내부 OCR 서버 base URL. Compose는 `http://ocr:8000` |
| APICK_API_KEY | APICK 키. 서버에서만 사용 |

HTTPS 서비스 환경과 기존 `SOCIAL_LOGIN_ENABLED` 설정이 필요하다. 키를 교체하면 기존 임시 암호문은 읽을 수 없으므로 진행 중 세션의 만료 · 폐기 정책과 함께 교체한다. 운영 키 · 백업 설정은 이 작업에서 변경하지 않는다.

활성화 전 확정된 동의 본문 · 화면, APICK 처리위탁 계약 적용, 전용 키와 DB 접근권한 · 백업 보관 정책을 확인한다. PM 전달 문구는 초안이며 이 문서나 항목명이 법적 검토를 대체하지 않는다.

CI는 합성 OCR 결과 · 가상 데이터 · 모의 HTTP 응답으로 추출, 암호화, 상태 전이, 만료, CSRF, API 계약을 검증한다. 실제 등록증 촬영본의 구형 · 신형 양식, 다국어 이름 · 국적, 촬영 품질별 인식률 및 실제 APICK 유료 연동은 별도 확인이 필요하다. 모든 등록증 양식 지원 완료로 간주하지 않는다. PDF도 합성 입력 검증이며 실제 발급 PDF 인식률 검증은 후속이다.

공식 연동 명세: https://apick.app/dev_guide/identi_card5

APICK 처리위탁 약정: https://apick.app/privacy_entrustment

생년월일은 계정 생성 후 온보딩에서 입력하고 마치기 요청에서 만 18세 이상을 검사한다. 미완료 상태에서 재접속하면 항상 생년월일부터 다시 시작한다. [생년월일 API 변경](signup-birth-date.md)을 참고한다.

## 서비스 지원 체류자격

등록증에서 확인한 체류자격은 `D-2`만 허용한다. `D-4` 등 미지원 체류자격은 `422 UNSUPPORTED_VISA`다. 뒷면·PDF 후속 확인과 전화번호 가입 확정에서도 재검사한다. 등록증 인증 기록에는 `D-2`를 보존하고, 온보딩에서 사용자가 선택한 `studyProgram`으로 `D-2-1·D-2-2·D-2-3·D-2-4·D-2-6`을 생성해 프로필에 저장한다. 등록증에 세부 코드가 있다는 전제의 비교는 하지 않는다.
