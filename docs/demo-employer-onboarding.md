# 사업주 온보딩 임시 시연

## 적용 범위

- Google 사업주 계정 `sunny047069@gmail.com`과 샘플 번호 `312-45-78124` 조합만 지원한다.
- Google이 이메일을 검증한 로그인에서 서버가 subject를 기록한다. 요청 본문에 이메일을 넣거나 LOCAL·카카오 계정으로 같은 이메일을 사용하는 것으로는 적용되지 않는다.
- 샘플 문서는 실제 사업자 인증을 증명하지 않는다. 해당 조합에만 국세청 상태 조회를 생략하는 시연 결과를 사용한다.
- 새 환경 변수나 켜기/끄기 설정은 없다. 아래 임시 코드를 삭제하여 제거한다.
- 유학생 시연 계정 및 외국인등록증 API는 변경하지 않는다.

## 프론트 사용 순서

1. 기존 `GET /api/auth/social/google?role=EMPLOYER`로 지정 계정에 로그인한다. 이미 로그인 중이라면 배포 후 다시 로그인한다. 유학생 전용 `/api/auth/social/demo/google`은 사용하지 않는다.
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
- 사업자번호 중복 제한은 유지한다. 이미 등록 완료한 계정은 다시 온보딩할 수 없다. 이 작업은 사업주 초기화 명령이나 탈퇴 정책을 추가하지 않는다.
- 샘플 파일 자체의 OCR 인식 성공 여부는 실제 파일 업로드로 확인해야 한다. CI에서는 OCR/국세청을 모의하여 인증 분기와 저장을 검증한다.

## 시연 종료 후 코드 제거

1. `TemporaryEmployerBusinessDemo`와 `SocialAuthService`의 employerDemo 주입·recordLogin 호출을 제거한다.
2. `EmployerOnboardingService`의 demo 주입·allows 분기를 제거하고 항상 국세청을 조회한다. 최종 저장 호출을 `createWorkplace`로 되돌린다.
3. `WorkplaceService`의 demo 주입 및 createOnboardingWorkplace 전용 진입을 제거하여 원래 단일 등록 경로로 되돌린다.
4. 컨트롤러 Swagger의 임시 시연 설명과 해당 시연 테스트·이 문서를 제거한다. 일반 온보딩 테스트는 유지한다.
5. 새 Flyway 마이그레이션으로 `temporary_employer_business_demo`를 삭제한다. 이미 적용된 V46 파일은 삭제하거나 수정하지 않는다.
6. 남아 있는 샘플 계정·사업장 기록을 확인하고 필요한 정리 범위를 별도로 정한다. 테이블 삭제만으로 기존 사업장이 자동 삭제되지는 않는다.
