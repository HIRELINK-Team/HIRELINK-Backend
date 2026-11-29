# 사업주 온보딩 임시 시연

## 적용 범위

- Google 사업주 계정 `re.fit303@gmail.com`과 샘플 번호 `312-45-78124` 조합만 지원한다.
- Google이 이메일을 검증한 로그인에서 서버가 subject를 기록한다. 요청 본문에 이메일을 넣거나 LOCAL·카카오 계정으로 같은 이메일을 사용하는 것으로는 적용되지 않는다.
- 샘플 문서는 실제 사업자 인증을 증명하지 않는다. 해당 조합에만 국세청 상태 조회를 생략하는 시연 결과를 사용한다.
- 새 환경 변수나 켜기/끄기 설정은 없다. 아래 임시 코드를 삭제하여 제거한다.
- 유학생 시연 계정 및 외국인등록증 API는 변경하지 않는다.

## 프론트 사용 순서

1. 사업주 페이지의 일반 Google 로그인에서 지정 계정을 선택한다. 회원가입을 반복하는 기본 초기화에는 전용 로그인 주소나 Google offline 동의가 필요하지 않다. Google 연결 해제까지 함께 하려는 경우에만 `https://hirelink.site/api/auth/social/demo/employer/google`에서 먼저 로그인한다. 유학생 전용 `/api/auth/social/demo/google`은 사용하지 않는다.
2. 기존 약관·휴대전화 인증과 사업주 계정 생성 과정을 진행한다.
3. `POST /api/employers/me/onboarding/restart`로 attemptId를 받는다.
4. 이후 요청에 Bearer 토큰과 `X-Onboarding-Attempt`를 넣는다.
5. `POST /api/employers/me/onboarding/business-registration/ocr`에 `businessRegistrationFile`로 샘플 파일을 업로드한다. PDF·JPG·PNG, 최대 5MB와 실제 OCR 성공은 필수다. 원본은 보관하지 않는다.
6. 인식한 번호를 확인한다. 오인식된 번호는 `312-45-78124`로 수정할 수 있다. 번호 자체를 인식하지 못해 422가 나면 재업로드해야 한다.
7. `POST /api/employers/me/onboarding/business-registration/verify`에 `businessRegistrationNumber`를 보낸다. 지정 조합이면 국세청 호출 없이 기존 스키마의 `valid=true`가 반환된다.
8. 기존 `POST /api/employers/me/onboarding`으로 이름·유입 경로·사업장·주소 등을 최종 제출한다. 서버가 시연 자격과 최종 번호를 다시 확인한다. 샘플 조합만 국세청 호출을 생략한다.

추가 프론트 분기나 새 요청 필드는 없다. 일반 `/api/workplaces` 등록 및 `/api/workplaces/business-registration/verify`에는 예외를 적용하지 않는다. 반드시 위 온보딩 API를 사용한다.

## 유지되는 제약

- OCR 미완료·실패, 시도 만료/다른 로그인, 인증하지 않은 번호, 인증 이후 번호 변경은 기존과 동일하게 차단한다.
- 다른 계정 또는 다른 번호는 기존 국세청 상태 조회를 수행한다.
- 사업자번호 중복 제한은 유지한다. 이미 등록 완료한 계정은 다시 온보딩할 수 없다. 아래 초기화 명령으로 지정 시연 계정을 가입 전으로 되돌릴 수 있다. 일반 회원 탈퇴·30일 복구 정책과는 별개다.
- 샘플 파일 자체의 OCR 인식 성공 여부는 실제 파일 업로드로 확인해야 한다. CI에서는 OCR/국세청을 모의하여 인증 분기와 저장을 검증한다.

## 반복 시연 초기화 명령

SSM으로 접속한 **서버 터미널**에서 실행한다. 시연 중인 브라우저의 작업을 멈춘 뒤 진행한다. 비밀번호·토큰·회원 ID는 명령에 입력하지 않는다. 아래 명령을 안내할 뿐, 배포 과정에서 실제 계정을 초기화하지 않는다.

먼저 데이터 변경 없는 확인:

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-employer-reset.sh --check
```

`CHECK OK`가 나오면, 다시 가입 시연할 때 실행:

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-employer-reset.sh --reset
```

### 기본 초기화: 회원가입부터 다시 QA

- `--check`는 삭제할 사업장·공고·지원·제안·채용 완료·문의 건수를 보여준다. 데이터를 삭제하지 않는다.
- `--reset`은 지정된 Google 사업주 계정의 회원 정보, 약관 동의, 전화번호 인증, 로그인 토큰, 프로필, 사업장, 공고, 근무시간, 온보딩 시도, 가입 초안, 문의를 삭제한다.
- 해당 공고에 연결된 추천·지원·채용 제안·채용 완료·팝업 알림도 삭제한다. 상대 유학생 화면에서도 해당 QA 이력이 사라진다. 유학생 계정·프로필·서류 및 다른 사업주의 공고·지원·채용은 삭제하지 않는다. 삭제된 공고가 포함된 추천 배치는 갱신 대상으로 표시하고, 다른 추천 항목은 보존한다.
- `RESET COMPLETE`가 나오면 기존 HIRELINK 브라우저 탭을 닫고 **새 시크릿 창에서 사업주 페이지 → Google 로그인 → 지정 계정**을 선택한다. **약관 → 전화번호 인증 → 이름·유입 경로 → 예시 사업자등록증 업로드·사업장 입력**부터 다시 가입한다. 프론트는 과거 토큰·온보딩 상태를 재사용하지 않고 새 소셜 결과의 `SIGNUP_REQUIRED`를 처리해야 한다.
- 기본 초기화는 **Google 연결을 유지**한다. Google 계정 선택/동의 화면이 생략되더라도 HIRELINK 회원가입은 새로 진행한다. 연결 해제용 토큰이 없어서 회원가입 초기화가 막히지 않는다.
- `re.fit303@gmail.com`과 예시 번호 `312-45-78124` 조합은 재가입 후에도 계속 사용할 수 있다. 코드의 시연 허용 규칙은 초기화로 삭제되지 않는다. 일반 회원 탈퇴·30일 복구와는 별개이며 초기화된 QA 기록은 복구되지 않는다.
- `No designated demo account or signup draft found` / `Already reset`: 대상 가입 정보가 없어 변경하지 않았다. 새 회원가입을 진행하면 된다. 이전 시연 계정의 오래된 시연 기록은 삭제하지 않는다.
- `verified demo identity is missing`: 이메일이 같은 계정은 있지만 검증된 시연 identity가 없어 삭제하지 않았다. 지정 Google 계정으로 사업주 페이지에서 한 번 로그인한 뒤 다시 확인한다. 이메일만 같다는 이유로 다른 가입 방식의 계정을 삭제하지 않는다.
- 추가 소셜 연결, 중복 이메일 계정, 역할 불일치, 보관 중인 사업자등록증 원본 파일 또는 알 수 없는 외래키 관계가 있으면 중단한다. 일부 데이터만 삭제된 상태로 커밋하지 않는다.
- SMS 발송 이력과 재발송 제한은 유지된다. 즉시 여러 번 인증하면 기존 재발송 제한이 적용될 수 있다.

### 선택 사항: Google 연결도 해제

회원가입 재시작에는 필요하지 않다. 연결 자체도 지우려면 지정 계정으로 전용 주소에서 offline 동의를 받은 뒤 다음을 실행한다.

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-employer-reset.sh --check-unlink
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-employer-reset.sh --reset-and-unlink
```

- Google 해제용 토큰이 없으면 이 옵션만 중단된다. 기본 `--reset`은 사용할 수 있다.
- Google 해제가 실패하면 DB 삭제를 롤백한다. Google 해제 직후 DB 커밋/통신이 실패하면 외부 연결 해제만 완료됐을 수 있으므로 `--check` 후 재시도한다.
- Google 계정 자체를 삭제하거나 Google에서 로그아웃하는 기능은 아니다.
- Google 토큰은 기존 `REGISTRATION_ENCRYPTION_KEY`로 암호화하며 초기화 성공 시 삭제한다. 새 환경 변수는 필요하지 않다.

### 유학생 초기화와 구분

| 대상 | 지정 Google 계정 | 로그인 시작 주소 | 서버 스크립트 |
| --- | --- | --- | --- |
| 유학생 | hirelink04@gmail.com | https://hirelink.site/api/auth/social/demo/google | deploy/demo-reset.sh |
| 사업주 | re.fit303@gmail.com | https://hirelink.site/api/auth/social/demo/employer/google | deploy/demo-employer-reset.sh |

유학생은 기존 명령을 그대로 사용한다:

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --check
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --reset
```

두 명령 모두 대상이 코드에 고정되어 있다. 사업주 초기화는 유학생 계정·서류를 보존하지만 해당 사업주 공고와 연결된 QA 지원·채용 기록은 함께 삭제한다. 유학생 초기화는 사업주 데이터를 삭제하지 않는다. 유학생은 지원/채용 관계 등이 생기면 기존 보호 조건에 따라 중단한다. 학업 서류 원본은 기존 정리 큐에서 삭제하며 즉시 삭제를 보장하지 않는다.

## 시연 종료 후 코드 제거

1. 시연 계정·샘플 사업장을 정리하려면 먼저 위 `--reset`을 실행한다. Google 연결도 정리하려면 대신 `--reset-and-unlink`를 사용한다. 이후 `TemporaryEmployerBusinessDemo`와 `SocialAuthService`의 employerDemo 주입·recordLogin 호출을 제거한다.
2. `EmployerOnboardingService`의 demo 주입·allows 분기를 제거하고 항상 국세청을 조회한다. 최종 저장 호출을 `createWorkplace`로 되돌린다.
3. `WorkplaceService`의 demo 주입 및 createOnboardingWorkplace 전용 진입을 제거하여 원래 단일 등록 경로로 되돌린다.
4. `TemporaryOnboardingDemoController.startEmployer`와 SecurityConfig의 사업주 시연 GET 허용 경로, SocialLoginConfig의 employerOnboardingDemo 조건을 제거한다. 학생용 메서드·로그인 조건은 유지한다. `TemporaryEmployerDemoReset.java`, `deploy/demo-employer-reset.sh`, CI의 사업주 CLI 검사 줄, 사업주 시연 테스트·Swagger 설명·이 문서를 제거한다. 일반 온보딩 테스트는 유지한다.
5. 새 Flyway 마이그레이션으로 `temporary_employer_business_demo`를 삭제한다. 이미 적용된 V46·V47 파일은 삭제하거나 수정하지 않는다. 다른 유학생 시연 코드가 남아 있다면 build.gradle의 mainClass 명시와 학생 CLI 검사는 유지한다.
6. 초기화 보호 조건 때문에 남아 있는 샘플 계정·사업장 기록이 있다면 필요한 정리 범위를 별도로 정한다. 테이블 삭제만으로 기존 사업장이 자동 삭제되지는 않는다.
