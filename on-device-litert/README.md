# 기기 내 자료 요약

사용자가 앱의 자료 요약에서 Gemma 4 E2B 또는 E4B 다운로드를 요청하면 Android 앱이 모델 파일을 내려받는다. 파일 검증에 성공한 뒤 로컬 선택을 저장한다. 설치 후부터 오프라인에서도 요약할 수 있다. 모델 데이터는 앱 전용 저장소에 있고 빌드에는 포함되지 않는다.

| 선택 | 다운로드 크기(대략) | 배포 파일 |
|---|---:|---|
| Gemma 4 E2B | 2.59 GB | [LiteRT E2B](https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm) |
| Gemma 4 E4B | 3.66 GB | [LiteRT E4B](https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm) |

다운로드 크기 외에 CPU 가중치 캐시를 생성할 공간이 필요하다. 첫 실행은 캐시를 만드는 시간이 추가된다.

## 앱 통합

`GemmaModelStore.get(context).state`는 현재 선택, 설치된 모델, 다운로드 중인 모델과 받은 바이트 수를 제공한다. 모델 선택은 사용자가 다운로드 또는 설치본 사용을 요청할 때 호출한다.

```kotlin
val store = GemmaModelStore.get(context)
store.select(GemmaModel.E4B)
val model = OnDeviceSummarizer(context)
val result: ApiResult<String> = model.summarize(resourceText)
val schedule: ApiResult<List<ScheduleEvidence>> = model.extractSchedules(
    title = "실험 안내",
    sections = listOf("본문" to resourceText, "첨부 2쪽" to pageTwoText),
)
```

다운로드 오류는 호출자가 표시하고 다시 시도할 수 있다. 선택된 모델 파일이 없으면 요약은 `NOT_FOUND`를 반환한다. 추론 실패도 `ApiResult.Failure`로 전달한다. 원문과 요약은 기기 안에서 처리한다.

## 실행 설정

Android API 26 이상, 64비트 ARM 또는 x86 프로세스에서 LiteRT-LM 0.16.1의 CPU 백엔드를 사용한다. 두 모델의 K/V 캐시는 배포 그래프에 고정된 INT8이다. 자료 요약은 2,048토큰 컨텍스트에서 구간별로 최대 160토큰을 생성한다. 긴 자료는 단어 경계를 우선해 나누고 원문 순서대로 각 구간의 요약을 표시한다. 추론 중 앱이 취소를 요청하면 진행 중인 생성을 중단한다.

자료 요약은 날짜·수치와 조건의 대응을 틀릴 수 있으므로 화면에서 원문과 함께 확인한다. 기존 일정·과제 추출에 모델을 연결하는 앱은 `store.selectedFile()`로 설치 파일을 얻고 `LiteRtTextEngine`을 `CanvasSchoolBackend.open`의 `device` 인자에 전달할 수 있다.

## 문서 일정 추출

선택한 모델이 각 구간에서 일정에 해당하는 행 범위를 고른다. 앱은 해당 범위의 자료 원문과 전달받은 본문·페이지 표지를 돌려준다. 제출 기한, 날짜만 있는 일정, 변경 전후 시각과 취소 여부는 인용문에 쓰인 형태로 표시한다. 여러 구간의 근거가 겹치면 원문 위치로 합친다. 한 문서를 검사할 때 엔진을 한 번 초기화하며, 한 구간의 출력이라도 해석할 수 없으면 호출 전체에 오류를 돌려준다. 모델이 선택한 범위에 더해 같은 행에 시점과 제출 마감이 명시된 경우나 표의 일시 표지와 바로 다음 날짜 행도 그대로 가져온다. 예시·가정·기록용 숫자는 보완 대상에서 제외한다. 모든 구간에서 검사가 성공하고 근거가 남지 않은 경우에만 빈 목록을 반환한다.
