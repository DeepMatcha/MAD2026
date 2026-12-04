# 학교 계정 OAuth 중계

Android 앱은 시스템 브라우저에서 중앙대 eClass의 로그인과 앱 사용 동의를 진행한다. 학생은 학교 화면에 통합 ID·비밀번호를 입력한다. 이 중계는 학교가 돌려준 인가 코드를 Canvas 토큰으로 교환한다. 사용자가 자신의 API 토큰을 발급할 필요가 없다.

## 운영 설정

학교 Canvas 관리자에게 MAD 앱의 Developer Key를 발급받고 외부 HTTPS 콜백 주소를 등록한다. 웹 서버에서 이 디렉터리의 WSGI 애플리케이션을 실행하고 Android 빌드의 Gradle 속성 또는 환경 변수 `MAD_SCHOOL_OAUTH_BASE_URL`에 같은 서버의 공개 HTTPS 기본 URL을 설정한다. 예를 들어 `./gradlew :app:assembleDebug -PMAD_SCHOOL_OAUTH_BASE_URL=https://auth.example.edu/school`로 빌드한다. 이 속성을 비워도 기존 디버그용 개인 토큰 연결을 사용할 수 있다. 예를 들어 중계 주소가 `https://auth.example.edu/school`이면 콜백은 `https://auth.example.edu/school/callback`이다. 프록시는 `/school` 접두사를 제거한 경로를 WSGI에 전달한다.

| 서버 환경 변수 | 값 |
| --- | --- |
| `CANVAS_CLIENT_ID` | 학교가 MAD에 발급한 Developer Key ID |
| `CANVAS_CLIENT_SECRET` | 해당 키의 비밀값. 서버의 비밀 설정에 보관 |
| `CANVAS_REDIRECT_URI` | 학교에 등록한 HTTPS `/callback` 주소 |
| `SCHOOL_OAUTH_DB` | 서비스 계정의 전용 디렉터리 안에 둘 SQLite 파일의 절대 경로 |
| `CANVAS_SCOPES` | 선택값. 학교에서 승인한 Canvas API 범위를 공백으로 구분. 키가 범위를 요구할 때 지정 |

Python 3 표준 라이브러리로 실행한다. 서비스 계정에만 쓰기 권한이 있는 SQLite 디렉터리를 준비한다. 기존 WSGI 런타임에는 `broker:create_app()`을 전달한다. 예를 들어 Gunicorn이 설치된 환경에서는 `gunicorn --bind 127.0.0.1:8767 'broker:create_app()'`으로 시작할 수 있다. 로컬 확인에는 `python3 broker.py`로 루프백 리스너를 사용할 수 있다.

프록시·서버·APM에서 요청 또는 응답 본문, 헤더, 콜백 쿼리 문자열을 기록하지 않도록 설정한다. Nginx에서 접근 로그가 필요하면 `$request`와 `$request_uri` 대신 `$request_method $uri $status`처럼 경로만 기록한다. 외부 접속은 HTTPS로 제공한다. 서버는 학교의 고정된 HTTPS 토큰 엔드포인트에만 연결한다.

## 앱과 서버 간 교환

1. 앱이 기기에 보관한 무작위 verifier의 SHA-256을 패딩 없는 base64url로 인코딩해 `POST /start`의 `challenge`로 보낸다. 응답의 `authorize_url`을 시스템 브라우저에서 연다.
2. Canvas가 등록된 `GET /callback`으로 돌아오면 서버가 발급한 `state`를 확인한다. 브라우저는 `mad2026://school-login/callback?state=…`로 앱을 연다. 앱 복귀 링크에는 상태 식별자만 들어간다.
3. 앱은 시작 당시 저장한 `state`와 `verifier`를 `POST /exchange`의 JSON 본문으로 보낸다. 성공하면 `access_token`, `refresh_token`, `expires_in`을 받는다. 202는 진행 중, 403은 사용자 거절, 400은 만료되었거나 유효하지 않은 요청이다. 공급자 일시 장애는 5xx로 반환하며 앱은 유효 시간 안에 다시 시도할 수 있다.
4. 앱이 `POST /refresh`에 저장한 `refresh_token`을 보내면 갱신된 토큰을 받는다. 학교가 새 refresh token을 주면 이를 저장하고, 생략하면 직전 값을 유지한다. 401이면 학생에게 다시 로그인을 안내한다.

SQLite에는 상태, challenge, 만료 시각과 교환 전까지의 인가 코드만 저장한다. 전송 중에는 코드를 DB에서 제거한다. 한 흐름의 유효 시간은 10분이며 기동 및 흐름의 생성·복귀·교환 때 만료 행이 정리된다. 운영 요청이 없는 시간에도 DB에서 만료 코드를 삭제하려면 서비스 계정의 타이머로 1분마다 `python3 broker.py --purge-expired`를 실행한다. 이 명령에는 `SCHOOL_OAUTH_DB`만 필요하다. 코드나 토큰 발급 직후 통신이 끊겨 교환 결과를 복구할 수 없으면 새 학교 로그인을 시작한다. 민감 데이터가 담길 수 있는 임시 DB는 서비스 소스나 일반 로그와 분리한다.

합성 테스트는 이 디렉터리에서 `python3 -m unittest -v`로 실행한다. [Canvas OAuth 절차](https://developerdocs.instructure.com/services/canvas/oauth2/file.oauth) · [Canvas 토큰 엔드포인트](https://developerdocs.instructure.com/services/canvas/oauth2/file.oauth_endpoints)
