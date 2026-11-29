# 사업주 온보딩 임시 시연

## 적용 범위

- Google 사업주 계정 `sunny047069@gmail.com`과 샘플 번호 `312-45-78124` 조합만 지원한다.
- Google이 이메일을 검증한 로그인에서 서버가 subject를 기록한다. 요청 본문에 이메일을 넣거나 LOCAL·카카오 계정으로 같은 이메일을 사용하는 것으로는 적용되지 않는다.
- 샘플 문서는 실제 사업자 인증을 증명하지 않는다. 해당 조합에만 국세청 상태 조회를 생략하는 시연 결과를 사용한다.
- 새 환경 변수나 켜기/끄기 설정은 없다. 아래 임시 코드를 삭제하여 제거한다.
- 유학생 시연 계정 및 외국인등록증 API는 변경하지 않는다.

## 프론트 사용 순서

1. 반복 시연은 `https://hirelink.site/api/auth/social/demo/employer/google`로 브라우저 전체 이동하여 지정 계정에 로그인한다. Google 연결 해제에 필요한 offline 동의를 받는다. 이미 가입 완료한 계정도 이 주소로 다시 로그인하면 초기화 준비가 된다. 유학생 전용 `/api/auth/social/demo/google`은 사용하지 않는다.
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

- `RESET COMPLETE`: 사업주 시연 계정·약관·전화번호 인증·로그인 정보·프로필·샘플 사업장·온보딩 시도·가입 초안을 지우고 Google 연결을 해제했다. 새 시크릿 창에서 위 사업주 시연 로그인 주소로 접속해 약관부터 다시 진행한다. 같은 번호의 샘플 등록증을 다시 사용할 수 있다.
- `No demo identity recorded` 또는 `Already reset`: 초기화할 시연 기록이 없어 변경하지 않았다.
- `Google reset permission missing`: 시연 전용 로그인 주소로 다시 로그인한 뒤 `--check`를 실행한다. 기존 일반 로그인만으로는 연결 해제용 토큰이 없을 수 있다.
- `Job postings exist`, `Inquiries exist`, `Non-demo workplace exists`: 온보딩 범위 밖 데이터가 있어 삭제·Google 해제를 하지 않았다. 일반 사업장/공고/채용 관계를 무조건 지우는 명령이 아니다.
- Google 해제 실패 시 DB 삭제를 롤백한다. DB와 외부 Google 처리는 단일 트랜잭션이 아니므로 Google 해제 직후 DB 커밋/통신이 실패하면 `--check` 후 `--reset`을 재시도한다. 이미 무효화된 토큰의 해제는 재시도 가능하다.
- Google 계정 자체를 삭제하거나 Google에서 로그아웃하는 기능은 아니다. 브라우저의 기존 HIRELINK 상태는 새 시크릿 창 등으로 비운다.
- SMS 발송 이력과 재발송 제한은 유지된다. 서버에 기존 설정된 `REGISTRATION_ENCRYPTION_KEY`로 Google refresh token을 암호화하고, 가입 초안 만료 후에도 명시적 초기화를 위해 유지한다. 초기화 성공 시 삭제하므로 키 교체/삭제 전에 초기화한다. 환경변수를 새로 추가할 필요는 없다.

### 유학생 초기화와 구분

| 대상 | 지정 Google 계정 | 로그인 시작 주소 | 서버 스크립트 |
| --- | --- | --- | --- |
| 유학생 | hirelink04@gmail.com | https://hirelink.site/api/auth/social/demo/google | deploy/demo-reset.sh |
| 사업주 | sunny047069@gmail.com | https://hirelink.site/api/auth/social/demo/employer/google | deploy/demo-employer-reset.sh |

유학생은 기존 명령을 그대로 사용한다:

```bash
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --check
sudo bash /home/ubuntu/HIRELINK-Backend/deploy/demo-reset.sh --reset
```

두 명령 모두 대상이 코드에 고정되어 있다. 사업주 초기화는 유학생 데이터를, 유학생 초기화는 사업주 데이터를 삭제하지 않는다. 유학생은 지원/채용 관계 등이 생기면 기존 보호 조건에 따라 중단한다. 학업 서류 원본은 기존 정리 큐에서 삭제하며 즉시 삭제를 보장하지 않는다.

## 시연 종료 후 코드 제거

1. 시연 계정·샘플 사업장을 정리하려면 먼저 위 `--reset`을 실행한다. 이후 `TemporaryEmployerBusinessDemo`와 `SocialAuthService`의 employerDemo 주입·recordLogin 호출을 제거한다.
2. `EmployerOnboardingService`의 demo 주입·allows 분기를 제거하고 항상 국세청을 조회한다. 최종 저장 호출을 `createWorkplace`로 되돌린다.
3. `WorkplaceService`의 demo 주입 및 createOnboardingWorkplace 전용 진입을 제거하여 원래 단일 등록 경로로 되돌린다.
4. `TemporaryOnboardingDemoController.startEmployer`와 SecurityConfig의 사업주 시연 GET 허용 경로, SocialLoginConfig의 employerOnboardingDemo 조건을 제거한다. 학생용 메서드·로그인 조건은 유지한다. `TemporaryEmployerDemoReset.java`, `deploy/demo-employer-reset.sh`, CI의 사업주 CLI 검사 줄, 사업주 시연 테스트·Swagger 설명·이 문서를 제거한다. 일반 온보딩 테스트는 유지한다.
5. 새 Flyway 마이그레이션으로 `temporary_employer_business_demo`를 삭제한다. 이미 적용된 V46·V47 파일은 삭제하거나 수정하지 않는다. 다른 유학생 시연 코드가 남아 있다면 build.gradle의 mainClass 명시와 학생 CLI 검사는 유지한다.
6. 초기화 보호 조건 때문에 남아 있는 샘플 계정·사업장 기록이 있다면 필요한 정리 범위를 별도로 정한다. 테이블 삭제만으로 기존 사업장이 자동 삭제되지는 않는다.
