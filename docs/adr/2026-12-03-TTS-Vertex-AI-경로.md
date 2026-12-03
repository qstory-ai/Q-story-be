# TTS를 Vertex AI로 먼저 부르기

## 상태

적용 (서비스 계정 키를 서버에 넣기 전까지는 꺼져 있음)

## 맥락

12-03 운영에서 답 음성이 계속 실패했다. Grafana 5xx 경보도 이것 때문이었다.

- AI Studio 키 3개 모두 `generate_requests_per_model_per_day limit 100`으로 429가 났다.
- gemini-3.8-flash-tts는 AI Studio Tier 1에서 프로젝트당 하루 100회다. 키를 늘려도 프로젝트 수만큼만 늘어난다.
- 한도는 태평양 자정(한국 17시)에 풀린다. 그 전까지는 음성이 나오지 않는다.

같은 모델을 Vertex AI(Google Cloud)로 부르면 종량제로 쓰고 하루 요청 수 한도가 없다. 3.8 flash TTS는 Vertex에서 GA다. 요청 몸통은 거의 같고 주소와 인증만 다르다.

## 결정

- 서비스 계정 키(`GEMINI_VERTEX_SERVICE_ACCOUNT_JSON`)가 있으면 세 TTS 인스턴스(실시간 답, prefetch, 나레이션 다시 만들기) 모두 Vertex를 먼저 부른다.
- Vertex가 429, 5xx, 연결 실패, 토큰 실패면 그 요청은 기존 AI Studio 키로 이어서 부른다. 400 같은 요청 오류는 넘기지 않는다. 키로 불러도 같은 오류라서다.
- 키가 비어 있으면 키 경로는 건너뛴다. Vertex만으로도 돈다.
- 인증은 서비스 계정 키로 cloud-platform 범위 토큰을 받아 Bearer로 붙인다. 토큰은 만료 5분 전까지 재사용한다. FCM, GA와 같은 방식이다.
- 위치는 기본 global. `GEMINI_VERTEX_LOCATION`으로 us, eu, 리전을 고를 수 있다.
- Vertex 문서는 목소리를 `voiceConfig.voice`로 받는다. AI Studio는 `prebuiltVoiceConfig.voiceName`이라 두 경로에서 몸통을 따로 만든다.
- Vertex 호출은 AI Studio 하루 한도 집계(디코 경고, Grafana 하루 호출 패널)에서 뺀다. 로그에 `backend=vertex`를 붙여 구분한다.

## 작업 내용

- `GeminiVertex` 추가. 서비스 계정 키 읽기, 토큰, Vertex 주소 만들기
- `GeminiTtsClient`
  - Vertex를 먼저, 그다음 키를 도는 `send()`로 두 경로(한 번에, 스트리밍)를 합침
  - `generateContent` 응답의 `candidates[].content.parts[].inlineData`(WAV) 읽기
  - 성공 로그에 `backend=key|vertex`
- `GeminiTtsConfig` 두 인스턴스에도 Vertex 전달
- `AppProperties.Gemini`에 `vertexServiceAccountJson`, `vertexProjectId`, `vertexLocation` 추가. `ttsConfigured`, `prefetchConfigured`는 Vertex만 있어도 참
- `application.yml`에 `GEMINI_VERTEX_SERVICE_ACCOUNT_JSON`, `GEMINI_VERTEX_PROJECT_ID`, `GEMINI_VERTEX_LOCATION`
- `LogEvents.GEMINI_TTS_VERTEX_FALLBACK`(`gemini-tts.vertex-fallback`) 추가
- Grafana 하루 호출 패널에서 `backend=vertex` 제외
- `GeminiTtsVertexTest` 추가

## 확인 방법

- `./gradlew test --tests '*GeminiTts*'`
- GCP 준비
  - 결제가 연결된 프로젝트에서 Vertex AI API를 켠다.
  - 서비스 계정을 만들고 Vertex AI 사용자(roles/aiplatform.user) 역할을 준다. JSON 키를 받는다.
- 서버 app.env에 `GEMINI_VERTEX_SERVICE_ACCOUNT_JSON`(base64 권장)을 넣고 재시작한다. 부팅 로그에 `gemini-vertex.enabled project=... location=global`이 찍히는지 본다.
- 답 음성을 한 번 만든다. 로그에 `gemini-tts.ok ... backend=vertex`가 찍히는지 본다.
- AI Studio 키가 429인 상태에서도 음성이 나오는지 본다.
