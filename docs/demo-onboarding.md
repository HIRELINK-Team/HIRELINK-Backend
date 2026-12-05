# 임시 유학생 온보딩 시연

대상: Google `hirelink04@gmail.com` 하나. 클라이언트가 보내는 이메일이 아니라 Google OIDC의 검증된 이메일·Google 고유 ID·STUDENT 유형으로 제한한다. 다른 계정이나 카카오, 사업주 가입은 시연 인증을 사용할 수 없다. 별도 켜기/끄기 설정은 없으며 시연 후 아래 임시 코드를 제거한다.

## 프론트 연결

### 파일 업로드를 포함하는 현재 시연 흐름

일반 Google 유학생 로그인 → 약관 저장 → 앞면 파일 선택 → 앞면 정보 확인 → 뒷면 파일 선택 → 뒷면 정보 확인 → 전화번호 인증 순서로 진행한다.

- 앞면은 `POST /api/auth/social/registration/front`, 뒷면은 `POST /api/auth/social/registration/back`을 사용한다. `multipart/form-data`의 `registrationFile` 한 개와 기존 가입 쿠키·CSRF 쿠키·`X-XSRF-TOKEN`을 보낸다.
- 서버가 검증한 Google·STUDENT·`hirelink04@gmail.com` 가입 세션만 이미지 내용과 무관하게 기존 더미 값을 받는다. OCR/APICK은 호출하지 않는다. 클라이언트가 이메일이나 시연 플래그를 보내지 않는다.
- JPG·PNG·WEBP, 최대 5MB, MIME/파일 시그니처 검사와 필수 약관·가입 세션 검사도 유지한다. PDF나 임의 텍스트 파일은 받지 않는다.
- 앞면 성공만으로 인증 완료되지 않는다. 뒷면 성공 후 전화번호 인증으로 진행한다. 앞면 재업로드 시 이전 뒷면 인증도 초기화된다. 30분 가입 세션은 연장하지 않는다.
- 프론트는 약관 직후 파일 없는 시연 POST를 호출하거나 촬영 화면을 건너뛰지 않아야 한다. 파일 업로드 핸들러가 기존 `demoResponse` 때문에 즉시 반환하는 분기도 제거해야 한다.
- 앞면 응답: `name=NGUYEN MINH AN`, `nationalityCode=VN`, `visaCode=D-2`, `registrationNumber=000101-5000000`, `issueDate=2024-01-01`.
- 뒷면 응답: `serialNumber=00000000001`, `stayExpiresOn=2027-12-31`, `cardVerified=true`, `stayDocumentVerified=false`, `requiresStayDocument=false`.
- 두 응답의 `signupExpiresAt`은 가입 세션 만료 시각이다. **일반 업로드 응답에는 허가일·신고일이 없다.** 해당 항목을 임의 날짜로 채우지 않는다. 기존 앞면·뒷면 DTO 계약은 유지한다.
- 원본 파일은 저장하지 않는다. 더미 등록번호·발급일은 앞면에서 뒷면 처리까지 암호화 임시 저장하며, 유효한 뒷면 처리 후 제거한다. 실제 진위 조회나 정식 회원 정보에는 사용하지 않는다.
- 다른 계정의 OCR/APICK과 재학·성적·TOPIK 서류 흐름은 변경하지 않는다. Google 연결 해제를 포함하는 초기화 권한 준비는 아래 안내대로 별도로 진행한다.

### 기존 파일 없는 시연 흐름 (호환성 유지)

아래 API는 기존 클라이언트를 위해 유지한다. **파일 선택을 보여주는 현재 흐름에서는 아래 시연 POST를 호출하지 않는다.**

1. 일반 유학생 Google 로그인 `GET /api/auth/social/google?role=STUDENT`으로 시작할 수 있다. 별도 프론트 시연 페이지나 sessionStorage의 시연 표시를 필수 조건으로 두지 않는다. Google 연결 해제까지 포함한 초기화를 준비하려면 `GET /api/auth/social/demo/google`로 로그인해 offline/consent 동의를 받는다. 이 추가 권한은 시연 API 사용 조건이 아니다.
2. 기존대로 CSRF 조회 → `POST /api/auth/social/result` → `SIGNUP_REQUIRED` → 약관 표시·저장을 진행한다.
3. 신규 가입 세션에서 `GET /api/auth/social/demo/registration`을 조회한다. `{"available":true}`인 경우에만 약관 저장 성공 후 `POST /api/auth/social/demo/registration`을 본문 없이 호출한다. 가입 쿠키와 CSRF 쿠키·`X-XSRF-TOKEN` 헤더를 포함한다.
4. POST가 **200으로 성공한 뒤** 외국인등록증 촬영·PDF 인증을 건너뛰고 기존 전화번호 인증으로 진행한다. 시연 확인 화면을 보여줄 경우 아래 응답 필드를 연결하고, 확인 후 전화번호 인증으로 이동한다. GET true만으로 넘어가지 않는다. 일반 계정(false)은 기존 등록증 흐름을 그대로 사용한다.
5. 전화번호 인증 성공 시 계정 생성, 이후 이름·생년월일·학업과정·매칭 조건 등 기존 온보딩을 그대로 진행한다. 재학·성적·TOPIK 서류와 배지 조건은 우회하지 않는다. 기존 `LOGIN` 결과를 받았다면 이미 계정이 있으므로 반복 시연 전 초기화가 필요하다.

시연 등록증 정보는 `NGUYEN MINH AN`(응우옌 민안), 국적 `VN`, 비자 `D-2`, 고정 만료일 `2027-12-31`이다. 실제 외국인등록번호·일련번호·원본 파일은 만들거나 저장하지 않는다. 응답의 일련번호는 표시용 더미이며 가입 정보에 저장하거나 실제 진위 조회에 사용하지 않는다. 일반 OCR/APICK API는 호출하지 않는다. 등록일은 일반 가입과 같이 전화번호 인증 성공으로 계정 생성할 때 기록한다. 같은 가입 세션에서 POST를 반복해도 최초 준비 시각을 유지하며, 기존 시연 초안의 만료일이 다르면 `2027-12-31`으로 갱신한다. 이미 생성된 회원의 등록증 정보는 이 변경으로 수정하지 않는다. 프론트가 만료일을 표시한다면 응답의 `stayExpiresOn`을 사용하고 이전 예시 날짜를 재사용하지 않는다. 날짜와 일련번호는 아래 시연 전용 응답에서 제공한다. 일반 OCR 앞면·뒷면 API의 계약은 변경하지 않는다.

### 확인 화면 필드 연결

`POST /api/auth/social/demo/registration`의 200 응답은 `TemporaryRegistrationDemoResponse`다. 기존 인증 상태·가입 세션·날짜·일련번호 필드는 유지하며 앞면 확인 화면의 네 필드가 추가된다. 프론트에서는 아래 필드를 사용하고 `-` 또는 피그마 예시를 고정으로 표시하지 않는다. 표시용 가짜 등록번호는 가입 정보에 저장하거나 실제 진위 조회에 사용하지 않는다.

| 화면 항목 | 응답 필드 | 시연 값 |
| --- | --- | --- |
| 이름 | `name` | `NGUYEN MINH AN` |
| 국적 | `nationalityCode` | `VN` (화면에서 베트남으로 표시) |
| 체류자격 | `visaCode` | `D-2` |
| 등록번호 | `registrationNumber` | `000101-5000000` (표시용 가짜 번호 전체) |
| 발급일자 | `issueDate` | `2024-01-01` |
| 신고일 | `reportDate` | `2024-01-01` |
| 허가일자 | `permitDate` | `2027-12-01` |
| 카드 만료일 | `stayExpiresOn` | `2027-12-31` |
| 일련번호 | `serialNumber` | `00000000001` (문자열, 선행 0 유지) |

날짜는 ISO 형식이며 화면에서 `YYYY.MM.DD`로 표시할 수 있다. 이전 예시 날짜 대신 이번 요청의 응답을 사용한다. 시연 응답의 `cardVerified=true`, `stayDocumentVerified=false`, `requiresStayDocument=false`는 유지한다. `signupExpiresAt`은 카드 만료일이 아닌 가입 세션의 만료 시각이다. 허가일은 시연을 위한 미래 날짜이며 실제 허가 정보를 의미하지 않는다. 이 표의 더미는 시연 대상 계정에만 제공된다.

주요 오류:
- 401 `INVALID_SOCIAL_SESSION`: 가입 세션 없음/30분 만료 → 시연 로그인부터 다시 시작
- 403 `DEMO_NOT_ALLOWED`: 시연 대상 아님 → 일반 가입 흐름
- 403 `INVALID_CSRF_TOKEN`: 기존 CSRF 쿠키와 헤더 확인
- 400 `REQUIRED_TERMS_NOT_AGREED`: 필수 약관 저장 먼저 진행
- 409 `SOCIAL_ACCOUNT_ALREADY_REGISTERED`: 이미 계정 생성 → 반복 시연 전에 서버 초기화
- 503 `REGISTRATION_VERIFICATION_UNAVAILABLE`: 기존 등록증 기능/암호화 설정 확인

기존 서버의 소셜 로그인·등록증 기능 설정과 `REGISTRATION_ENCRYPTION_KEY`를 사용한다. 별도의 시연 활성화 환경변수는 추가하지 않는다. 초기화용 Google refresh token은 이 키로 암호화해서 별도 임시 테이블에 보관한다. 가입 세션이 만료돼도 명시적 초기화가 가능하도록 유지하며, 초기화 성공 시 지운다. 키를 교체/삭제하기 전에 먼저 초기화한다.

## 반복 시연용 서버 명령

SSM 터미널에서 실행한다. 평소 서비스 회원 탈퇴를 호출하는 명령이 아니다. 실수로 일반 회원 ID를 입력할 수 없도록 대상 인자를 받지 않는다. **현재는 명령을 제공할 뿐 실제 계정 초기화는 실행하지 않는다.**

일반 로그인만 했고 초기화용 Google 권한을 받은 적이 없다면, 먼저 `https://hirelink.site/api/auth/social/demo/google`에서 지정 계정으로 로그인하고 콜백까지 완료한다. 일반 로그인 시연 성공만으로 초기화용 토큰이 저장되는 것은 아니다. 이 명령은 Google 연결 해제까지 수행하므로 기존 권한 조건을 유지한다.

먼저 대상 확인(데이터 변경 없음):

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --check
```

다시 시연할 때만 실제 초기화:

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --reset
```

- 서버의 실행 중인 backend 컨테이너 환경·DB TLS 인증서를 사용한다. DB 비밀번호/토큰을 복사하거나 명령 인자로 넣지 않는다.
- 시연 기록이 있고 연결된 계정도 지정된 Google 유학생임을 검사한다. 미가입 상태면 해당 Google의 가입 초안만 정리한다. 가입 후에는 계정·약관·프로필·등록증·학업 서류 메타데이터·경력·매칭 조건·추천 기록·로그인 세션을 정리한다.
- 저장된 학업 서류 원본은 기존 파일 정리 큐에 넣어 정기 작업에서 삭제한다. 파일이 즉시 모두 삭제됐다고 표시하지 않는다.
- 실제 지원/채용 관계, 문의 기록, 온보딩 범위 밖 프로필 사진 또는 예상하지 못한 외래키 관계가 있으면 중단한다. 지원 이후 시연의 삭제 범위는 별도 작업이다. 다른 사업주나 유학생의 데이터는 변경하지 않는다.
- SMS 발송 이력과 발송 제한은 유지한다. 반복 시연 시 기존 인증번호 재발송 대기/횟수 제한이 적용된다.
- Google 연결 해제 성공 후에만 DB 삭제를 커밋한다. 실패하면 DB 삭제는 롤백하며 완료로 표시하지 않는다. 외부 Google 처리와 DB는 하나의 원자적 트랜잭션이 아니므로, 연결 해제 직후 DB 커밋/통신이 실패하면 `--check` 후 재시도한다. 이미 무효화된 Google 토큰도 재시도 가능하다.
- `RESET COMPLETE`가 나온 뒤 브라우저의 기존 로그인/가입 상태를 지우거나 새 시크릿 창에서 시연 시작 주소로 들어간다. Google 계정 자체의 로그아웃·삭제는 수행하지 않는다.

사업주 반복 시연은 별도 `deploy/demo-employer-reset.sh`를 사용한다. 계정·로그인 주소·두 명령의 차이는 [사업주 시연 안내](./demo-employer-onboarding.md#반복-시연-초기화-명령)를 참고한다.

## 시연 종료 후 코드 제거

1. 먼저 위 `--reset`을 실행해 계정/가입 초안/Google 연결을 정리한다. 파일 정리 큐 완료도 확인한다.
2. 프론트의 시연 시작 링크·대상 조회·시연 POST 분기를 제거한다.
3. 다음 임시 파일들을 삭제한다:
   - `domain/auth/controller/TemporaryOnboardingDemoController.java`의 학생용 start/available/prepare 메서드 및 의존성. 사업주 시연이 남아 있으면 startEmployer와 컨트롤러는 유지한다.
   - `domain/auth/service/TemporaryOnboardingDemoRegistry.java`
   - `domain/auth/service/TemporaryOnboardingDemoService.java`
   - `domain/auth/service/TemporaryRegistrationDemoData.java`
   - `temporarydemo/TemporaryOnboardingDemoReset.java`
   - `src/test/java/com/hirelink/domain/auth/TemporaryOnboardingDemoIntegrationTest.java`
   - `deploy/demo-reset.sh`, 이 문서
4. `SocialAuthService`의 temporaryDemo 필드·생성자 주입·recordLogin 호출, `SocialLoginConfig`의 onboardingDemo 조건, `SecurityConfig`의 학생용 demo matcher/GET 허용 목록을 제거한다. `SocialSignupRegistrationService.requireSession`을 private으로 되돌린다.
5. CI의 학생용 CLI 검사 줄을 제거한다. 사업주 CLI도 제거한 뒤에만 `build.gradle`의 mainClass 명시와 `Validate temporary demo CLI packaging` 단계 전체를 제거한다.
6. **적용된 V45 마이그레이션 파일은 삭제하지 않는다.** 새 마이그레이션으로 비어 있는 `temporary_onboarding_demo` 테이블을 제거한다. 기존 마이그레이션 이력은 보존한다.
7. `SocialSignupRegistrationService`의 앞면·뒷면 시연 분기를 제거해 항상 OCR/APICK을 사용하도록 복원한다. CI 검증 후 머지·배포한다. 일반 소셜 로그인·전화번호 인증·유학생 온보딩 API는 유지한다.
