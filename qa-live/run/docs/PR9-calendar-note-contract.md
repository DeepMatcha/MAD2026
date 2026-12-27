# PR #9 — 백엔드 협업 및 API 변경 안내

리뷰 코멘트: https://github.com/DeepMatcha/MAD2026/pull/9#issuecomment-7285304914

## 변경
- 날짜가 지정된 `NoteKind.LOCAL`을 `observeCalendar(range)`에 `kind=ASSIGNMENT`, `origin=USER`, `assignmentId=null`로 **읽기 전용 투영**합니다.
- ID는 원래 `NoteItem.id`를 재사용합니다. 별도 캘린더 이벤트를 저장하지 않습니다.
- `getCalendarItem(noteId)`에서도 같은 투영을 반환합니다.
- 변경/삭제/완료 처리에는 `NotesRepository.updateLocalNote`, `deleteLocalNote`, `setNoteCompleted`만 사용합니다.
- 변환 구현은 `contract/NoteCalendarProjection.kt` 한 곳에서 재사용합니다.
- 날짜 없는 노트, 학교 유래 과제·공지는 이 추가 투영에 포함하지 않습니다.
- `API.md` §2.2 및 §2.4 계약 설명을 수정했습니다.

## 리뷰 체크 포인트
1. `CalendarKind.ASSIGNMENT`로 보이는 사용자 노트가 Google 내보내기, 알림, 분석 대상에 의도치 않게 포함되지 않는지 확인
2. `getCalendarItem(noteId)` 일관성, 수정 및 삭제 시 NotesRepository API 강제
3. 동일 ID와 구간·완료 필터 동작이 데모/실제 저장소에서 동일한지 검토
4. `PlannerBackendTest`와 `DemoMadDependenciesTest`의 신규 회귀 테스트 확인

> 프론트엔드 측 변경만으로 백엔드 팀 리뷰 완료를 대신하지 않습니다. 팀원에게 이 변경 내용을 공유하고 확인을 받아야 합니다.
