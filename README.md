# MAD2026

과제, 강의 일정, Notes를 기기에서 관리하는 Android 앱입니다. 수집한 데이터와 사용자 설정은 기기에 저장합니다. [공통 Kotlin API 계약 v0.5](API.md)와 [협업 규칙](AGENTS.md)을 팀 간 기준으로 사용합니다.

## 빌드

JDK 17, Android SDK Platform 36, Build Tools 36.0.0이 필요합니다. 지원 기기는 Android 8.0(API 26) 이상입니다. Android Studio에서 저장소 루트를 열거나, 터미널에서 `ANDROID_HOME`을 지정하고 Gradle Wrapper를 실행합니다.

```sh
./gradlew :app:assembleDebug :contract:testDebugUnitTest :demo-data:testDebugUnitTest :backend:assembleDebug
```

실기기에 설치하려면 `adb devices`에서 대상 시리얼을 확인해 `ADB_SERIAL` 환경 변수로 지정합니다.

```sh
adb -s "$ADB_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
```

CT 777에서는 기존 도구를 사용합니다.

```sh
JAVA_HOME=/opt/android-jdk ANDROID_HOME=/opt/android-sdk GRADLE_USER_HOME=/cache/gradle \
  ./gradlew :app:assembleDebug
```

## 팀별 작업

| 모듈 | 역할 |
| --- | --- |
| `:contract` | 양 팀이 사용하는 Repository·Service 인터페이스, 모델과 구조화된 오류 |
| `:app` | Android 실행 진입점과 프론트엔드 작업 공간 |
| `:demo-data` | 개발용 합성 데이터 및 인메모리 구현 |
| `:backend` | 기기 저장소 및 연동을 구현할 백엔드 작업 공간 |

공통 베이스의 앱은 실행 확인용 화면을 엽니다. 프론트는 `(application as MadApplication).dependencies`로 계약과 예시 데이터를 이용하거나, 테스트에서 `DemoMadDependencies.create()`로 독립 인스턴스를 생성할 수 있습니다. 이 예시 구현은 프로세스 메모리를 사용합니다.

`frontend`와 `backend`는 같은 `main`에서 출발하고 각각 `main`을 대상으로 PR을 엽니다. 계약에 영향을 주는 변경은 [협업 규칙](AGENTS.md)에 따라 조율합니다.

## 프론트 구현 체크리스트

2026년 12월 2일 기준. [공통 API 계약](API.md), 최신 프론트 코드와 PR에 기록된 화면 요구사항을 기준으로 정리했습니다.

> **프론트 작업을 맡은 팀원과 에이전트에게**
> 작업을 시작할 때 이 목록과 관련 API 계약을 읽으세요. 연결된 PR과 현재 `main`을 먼저 확인하고, 이미 구현된 작업은 통합 상태를 확인하세요. 항목을 해결하고 앱의 실제 사용 경로에서 확인했다면 `main`에 반영하는 PR에서 해당 줄을 삭제하고 검증 방법을 PR에 적으세요. 일부를 해결했다면 남은 부분만 적으세요. 목록이 모두 해결되면 이 섹션을 삭제하세요.

### 통합 대기

- [x] 사용자 노트 편집, 폴더 삭제, 날짜 있는 노트의 Home·Weekly 연동을 확인하고 통합한다. [PR #9](https://github.com/DeepMatcha/MAD2026/pull/9)
- [ ] E4B 기기 요약, 개인 서버 요약과 공개 웹 크롤링을 확인하고 통합한다. [작업 브랜치](https://github.com/DeepMatcha/MAD2026/tree/feat/e4b-summary-agent-20261130)
- [ ] 학교 계정 테스트 연결과 동기화한 내 수업 자료 검색을 확인하고 통합한다. 두 흐름은 조사 시점의 로컬 `backend`에 있다.

### 학교 계정·과제·자료

- [ ] 데모의 토큰 로그인과 홈 요약 흐름을 확인하고 통합한다. 학교 브라우저 OAuth 활성화에는 학교 발급 Developer Key와 HTTPS 중계 서버가 필요하다. [토큰 연결 계약](API.md#25-연결인증) · [학교 OAuth 설정](school-oauth/README.md)
- [x] 첫 동기화 과목 선택과 과목별 동기화 켜기·끄기를 제공한다.
- [x] 마지막 동기화 성공 시각, 과목별 상태·부분 실패, 진행 중 취소와 실패분 재시도를 제공한다.
- [ ] 과목별 공지·파일·강의 목록과 상세를 연결한다. 학교 공지 노트에서 원본 자료를 열 수 있게 한다.
- [ ] 과제와 자료에서 eClass 원본 링크와 첨부파일을 열 수 있게 한다. 과제 상세에는 이용 가능 시각을 표시한다. 평가 기준은 화면에 이미 있으며 실제 Canvas 값은 백엔드 매핑이 필요하다.
- [ ] 학교 과제·공지를 기기에서 숨기고 복원하는 동작과 학교 일정의 마감일·시각을 기기에서 수정하는 동작을 연결한다.

### Home·Weekly·Notes

- [x] Home·Weekly에서 일회성 개인 일정을 추가·열기·수정·삭제할 수 있게 한다. 일반 일정과 가져온 일정의 상세 경로를 연결한다.
- [x] 학교 일정의 기존 날짜와 새 날짜를 비교하고 승인·거절하는 화면을 연결한다.
- [x] Home에서 날짜 선택 시 해당 날짜로 목록을 스크롤하고 전체·완료·남은 일·예정 건수 집계를 연결한다.
- [x] Weekly 시간표 등록에서 강의실과 반복 시작일을 입력·수정할 수 있게 한다.
- [x] Weekly의 `Timetable / Tasks` 전환과 종일 칸 `+N`에 가려진 항목의 목록을 연결한다. [Weekly PR #5](https://github.com/DeepMatcha/MAD2026/pull/5)
- [ ] Weekly 시간표 등록에 수업 방식(대면·온라인) 입력을 추가한다. 저장 계약이 필요하다.
- [x] 저장한 노트를 다른 폴더 또는 미분류로 이동하고, 선택적으로 마감 시각을 입력·수정할 수 있게 한다.
- [x] 폴더별 Notes에서 날짜별 섹션과 별도 `No Dates` 그룹을 표시한다.

### Google Calendar·설정·알림·AI

- [ ] Google 계정 연결·해제, 캘린더 선택 및 일정 가져오기·새로고침을 연결한다.
- [ ] Google Calendar 수동 내보내기와 전송 대기·실패 상태를 연결한다. 자동 내보내기 설정은 대상 캘린더 선택 정책을 확인한 뒤 연결한다.
- [x] 완료 항목 표시 여부, 자동 동기화 주기, 알림 유형과 마감 알림 시간을 설정할 수 있게 한다.
- [x] Android 13 이상에서 알림 권한 요청을 연결한다.
- [ ] 알림을 누르면 해당 과제나 날짜 변경 승인 화면으로 이동하게 한다. 백엔드 알림 인텐트에 대상 ID가 필요하다.
- [ ] 앱 전체 AI 모드와 준비 상태, 명시적인 AI 끄기를 연결한다. ChatGPT 구독 OAuth 연결·해제는 공식 연동 가능 범위를 확인한 뒤 연결한다.
- [ ] 자료 분석 진행 상태, 추출 후보와 근거, 수동검토 목록 및 승인·수정·무시를 연결한다.
- [ ] 자동 분석과 자동 반영 설정을 분리해 연결한다. 실제 자동 실행과 일정 반영은 백엔드와 함께 검증한다.

## Canvas·LearningX 접근 조사 기록
#### 당시 접근 확인
- Canvas 과목 정보·공지·과제·제출 상태 및 개별 첨부파일 다운로드
- LearningX 주차·차시, 자료 목록·상세, 영상 메타데이터
- LearningX 게시판 공개글·댓글, 출결 요약, 학습진도
- 강의계획서 뷰어
- 일부 웹 로그인 경로에서 API 키 인증이 동작하는 것을 확인했습니다.

#### 불가능 (단순 API 이용한 Query)
- Canvas 과목 파일 목록 및 일반 웹 세션 발급: 401
- 전자출석부: 별도 SSO 로그인 필요
- LearningX 원본 파일 다운로드: 500 서버 오류, 원인 미확인
