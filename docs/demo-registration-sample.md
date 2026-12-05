# 발표용 외국인등록증 샘플 인증

일반 사이트에서 각자의 Google 또는 Kakao 계정으로 유학생 가입을 진행한다. 이메일을 미리 등록할 필요 없다. 서버 설정이 켜져 있고 OCR 추출값이 아래 샘플 조건과 일치할 때만 시연 예외를 적용한다. **실제 OCR을 수행한 다음 온보딩을 막는 값만 보정하고 APICK 확인을 생략한다.** 실제 신분증 인증 성공을 의미하지 않는다.

## 원본과 화면에 표시할 값

이전 영주증 대신 `외국인등록증 앞면.jpg`, `외국인등록증 뒷면.jpg`의 샘플 내용을 사용한다. 파일명과 파일 해시는 판정에 사용하지 않으며 원본은 저장소에 포함하지 않는다.

- 앞면: 국적 `REPUBLIC OF UTOPIA`, 체류자격 `D-8`, 등록번호 `1234561234567`이 모두 일치해야 한다. 국적은 대소문자를 구분하지 않는다.
- 뒷면: 같은 가입 세션에서 샘플 앞면을 통과했고, OCR로 읽은 일련번호가 `10231111111`이어야 한다.
- 이름·발급일·만료일 등 기존 필수 값 검사는 유지한다. 허가일·신고일은 선택 값이며 없는 값을 만들지 않는다.

| 항목 | 원본에서 읽힌 값 | 시연 응답 |
| --- | --- | --- |
| 이름 | HONG SAMPLE | HONG SAMPLE 유지 |
| 국적 | REPUBLIC OF UTOPIA | VN (화면에는 베트남) |
| 체류자격 | D-8 | D-2 |
| 등록번호 | 1234561234567 | 000101-5000000 (표시용 더미) |
| 발급일 | 2023-04-01 | 그대로 유지 |
| 허가일 | 2023-04-01 | 그대로 유지 |
| 만료일 | 2025-04-01 | 2027-12-31 |
| 신고일 | 2023-04-01 | 그대로 유지 |
| 일련번호 | 1-023-111-1111 | 10231111111 (숫자 정규화) |

국적·체류자격·등록번호는 위 샘플 값일 때만 바꾼다. 만료일은 한국 기준 오늘보다 과거일 때 보정한다. 이름과 발급일·허가일·신고일·일련번호는 OCR 값이다. OCR 실패나 필수 값 누락을 더미 값으로 덮어 성공시키지 않는다.

## 가입 흐름과 프론트 연결

1. 기존 Google/Kakao 로그인에서 `role=STUDENT`로 시작하고 필수 약관에 동의한다.
2. 앞면 업로드 화면을 보여준다. 촬영하거나 선택한 `File`을 `FormData`의 `registrationFile`에 넣어 `POST /api/auth/social/registration/front`로 전송한다. 가입 쿠키와 기존 CSRF 처리는 유지한다.
3. 서버가 실제 OCR을 수행하고 앞면의 세 샘플 값을 비교한다. 모두 일치하면 위 표의 앞면 값만 보정한다. 프론트는 응답의 `name`, `nationalityCode`, `visaCode`, `registrationNumber`, `issueDate`를 표시한다.
4. 같은 가입 세션에서 샘플 뒷면을 `POST /api/auth/social/registration/back`의 `registrationFile`로 보낸다. 서버는 실제 OCR → 샘플 일련번호 확인 → 지난 만료일 보정 → 시연 인증 완료 순서로 처리한다.
5. 뒷면 확인 화면에는 `permitDate`(허가일), `stayExpiresOn`(만료일), `reportDate`(신고일), `serialNumber`(일련번호)를 표시한다. `permitDate`, `reportDate`는 일반 서류에 없으면 `null`이므로 없는 날짜를 만들어 표시하지 않는다. PDF 연장 확인 응답도 두 날짜는 `null`이다.
6. 샘플 성공 시 `cardVerified=true`, `stayDocumentVerified=false`, `requiresStayDocument=false`다. 기존 전화번호 인증을 완료해야 계정이 생성된다. 이후 프로필·학업·구직조건 등 나머지 온보딩을 진행한다. 재학·성적·TOPIK 서류는 이 예외 대상이 아니다.

뒷면 샘플 응답의 주요 필드:

```json
{
  "cardVerified": true,
  "stayDocumentVerified": false,
  "stayExpiresOn": "2027-12-31",
  "requiresStayDocument": false,
  "serialNumber": "10231111111",
  "permitDate": "2023-04-01",
  "reportDate": "2023-04-01"
}
```

프론트에서 이메일 비교나 더미 값 하드코딩, 전용 시연 API로 우회할 필요 없다. **재촬영·압축·크기 변경으로 파일이 달라져도 OCR 추출값이 일치하면 사용할 수 있다.** 글자가 잘리거나 흐려져 추출값이 달라지면 통과하지 못한다. 기존 파일 업로드와 카메라 촬영 경로를 사용할 수 있으며 JPG·PNG·WEBP, 최대 5MB 제한은 유지한다.

## 운영 서버 적용

먼저 이 변경이 포함된 **백엔드와 OCR 이미지를 모두 배포**한다. 백엔드만 바꾸면 새 허가일·신고일 추출이 반영되지 않는다. 아래는 배포 이후 환경변수 적용 절차이며, 문서 작성만으로 운영 서버에 적용되지는 않는다.

기존 `SOCIAL_LOGIN_ENABLED=true`, `REGISTRATION_VERIFICATION_ENABLED=true`, 유효한 `REGISTRATION_ENCRYPTION_KEY`가 필요하다. 기존 암호화 키를 새 키로 교체하지 않는다.

SSM에서:

```sh
sudo nano /etc/hirelink/backend.env
```

다음 한 줄을 추가하거나 기존 값을 수정한다. 중복 줄을 만들지 않는다.

```ini
REGISTRATION_SAMPLE_DEMO_ENABLED=true
```

기존 `REGISTRATION_SAMPLE_DEMO_FRONT_SHA256`, `REGISTRATION_SAMPLE_DEMO_BACK_SHA256`는 더 이상 읽지 않으므로 제거해도 된다. 해시 방식으로 시작한 진행 중 가입은 새 버전에서 앞면부터 다시 진행한다. 이미 생성된 계정은 영향이 없다.

nano 저장은 Ctrl+O → Enter, 종료는 Ctrl+X다. 백엔드 환경변수를 적용한다. 이 명령만으로 새 이미지 버전이 배포되는 것은 아니다.

```sh
sudo docker compose --env-file /etc/hirelink/deploy.env -f /home/ubuntu/HIRELINK-Backend/compose.deploy.yaml up -d --no-deps --force-recreate backend
sudo docker ps --format 'table {{.Names}}	{{.Status}}	{{.Image}}'
sudo docker exec hirelink-backend-1 printenv REGISTRATION_SAMPLE_DEMO_ENABLED
```

`healthy` 및 위 값이 `true`인지 확인한 후, 지정 계정이 아닌 발표자 Google/Kakao 계정에서 신규 가입을 시작하고 샘플 앞뒤 이미지를 업로드하거나 촬영한다. 화면 값이 표와 같은지 확인하고 전화번호 인증까지 진행한다. 설정 전체나 비밀키를 출력할 필요 없다.

발표 종료 후 `REGISTRATION_SAMPLE_DEMO_ENABLED=false`로 변경하고 같은 컨테이너 재생성 명령을 실행한다. 기본값도 false다.

## 실패·일반 사용자 처리

| 조건 | 처리 |
| --- | --- |
| 모드 OFF 또는 앞면 세 값 중 하나라도 불일치 | 기존 OCR·체류자격·국적·등록번호·APICK 검증 |
| 샘플 앞면 뒤에 뒷면 일련번호 불일치 | 422 `REGISTRATION_SAMPLE_MISMATCH`; 샘플 뒷면 재촬영·업로드 |
| 앞면 없이 뒷면, 다른 가입 세션의 뒷면 | 409 `REGISTRATION_FRONT_REQUIRED` |
| 샘플 처리 중 모드 OFF 또는 이전 해시 방식의 가입 세션 | 503 `REGISTRATION_SAMPLE_DEMO_UNAVAILABLE`; 앞면부터 재진행 |
| 실제 OCR 실패 또는 필수 정보 누락 | 기존 오류 반환, 임의 성공 처리 없음 |
| 필수 약관·쿠키·CSRF·파일 형식·용량 문제 | 기존 거절 유지 |

OCR 값 비교는 원본 파일이나 신분증 진위를 증명하지 않는다. 모드가 켜진 동안 동일한 샘플 값이 읽히는 이미지를 제출하는 신규 Google/Kakao 유학생 가입자에게 적용된다. 꺼도 이미 생성된 계정은 자동 삭제하지 않는다.

기존 `hirelink04@gmail.com` 전용 임시 시연 기능은 독립적으로 유지된다. 해당 계정은 기존처럼 정상 형식의 임의 이미지 업로드에 고정 더미 값을 받는다. 새 플래그를 끄는 것으로 기존 이메일 예외까지 종료되지는 않는다. 새 기능 제거 시 `RegistrationSampleDemo`, 서비스 연결부·설정·문서·테스트를 함께 제거한다. DB 변경은 없다.

온보딩 이후 `hirelink04@gmail.com`과 `re.fit303@gmail.com`의 QA 데이터 생성·정리는 별도 QA kit의 기존 절차를 사용한다. 이 변경은 계정 또는 더미 데이터를 삭제·생성하지 않는다.

## 검증

최종 앞뒤 원본을 로컬의 기존 PaddleOCR 모델로 실제 인식했다. 앞면은 약 3.8초, 뒷면은 약 11.9초였고 위 표의 원본 값이 모두 추출됐다. 운영 서버 처리 시간을 보장하는 측정은 아니다. 원본과 개인 문서는 GitHub/CI 또는 외부 OCR에 전송하지 않았다.

CI는 합성 바이트·텍스트와 OCR 클라이언트 대역으로 파일 바이트가 달라도 같은 OCR 값이면 승인되는지, 앞면 일부 값·뒷면 일련번호 불일치, Google/Kakao 가입, 실제 OCR 호출 여부, 네 값 보정, 오류 시 성공 처리 금지, 기존 일반 인증 경로, 세션·약관·전화번호 인증 및 OpenAPI 계약을 검증한다. 실제 샘플 OCR 결과와 CI 검증은 서로 구분한다. 재촬영·압축한 샘플의 실제 OCR 인식률은 별도 현장 확인이 필요하다.
