# 음성 대사와 연기 지시문 분리

## 상태

채택

## 맥락

이야기 전 활동에서 한국어 질문·대사보다 먼저 영어 문장을 낭독했다. `VoiceCastService`가 캐릭터의 영어 profile/direction과 `Read the following Korean line...` 지시문을 대사 앞에 붙였고, Gemini 3.8 TTS는 그 전체를 낭독할 문장으로 처리했다. 같은 입력을 읽는 중 대화, 후속활동, 선택지 미리 만들기, 관리자 재녹음에서도 사용했다.

## 결정

대사와 연기 설정을 `SpeechInput(text, style)`로 구분해 전달한다. Gemini 3.8에는 대사만 text로 보내고, 말투는 별도 메타데이터로 보낸다. 영어 단어를 지우는 필터는 쓰지 않아 아이가 정한 이름이나 실제 영어 대사는 보존한다.

[Gemini TTS 공식 문서](https://ai.google.dev/gemini-api/docs/speech-generation)의 Interactions `speech_metadata`와 [스트리밍 요청 형식](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/text-to-speech/prompting-guide)에 맞춘다. 명시적으로 2.5/3.1 모델로 되돌릴 때만 이전 프롬프트 형식을 어댑터에서 구성한다.

## 작업 내용

- 캐릭터 설정에서 대사와 스타일을 분리하고, 모든 서버 TTS 호출부에 타입을 적용한다.
- 한 번에 생성하는 Interactions 요청은 `input[].content[].annotations[]`에 `speech_metadata`를 보낸다.
- 스트리밍 GenerateContent 요청은 `parts[].speechMetadata.style`을 사용한다. 스트리밍 비활성화 시에도 동일하게 분리한다.
- 캐릭터 voice, 모델별 설정, 음량 보정과 PCM/WAV 처리는 유지한다. 환경 설정 예시를 실제 기본값인 3.8로 맞춘다.
- 영어 지시문 분리, 실제 영어 대사 보존, 스타일 없는 입력, 모델·voice 보존, 이전 모델 호환을 회귀 테스트로 확인한다.

## 확인 방법

- `gradlew test --no-daemon`: 825개 중 820개 통과, 기존 조건부 테스트 5개 건너뜀, 실패 0개.
- 수정한 Java 클라이언트로 실제 `gemini-3.8-flash-tts` 일반/스트리밍 API를 호출했다. 생성한 WAV를 별도 음성 인식으로 확인한 결과 둘 다 `표지에서 어떤 모습이 눈에 들어왔어? 네 생각을 들려줘.`만 나왔다. 길이는 각각 5.31초, 4.84초였다.
- 개발 서버 반영 후 실제 이야기 전 활동 응답과 스트리밍 낭독도 확인한다.
