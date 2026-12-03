# TTS를 Vertex AI로 먼저 부르기

## 상태

채택

## 맥락

12-03 운영에서 답 음성이 계속 실패했다. Grafana 5xx 경보도 이것 때문이었다.

- AI Studio 키 3개 모두 `generate_requests_per_model_per_day limit 100`으로 429가 났다.
- gemini-3.8-flash-tts는 AI Studio Tier 1에서 프로젝트당 하루 100회다. 키를 늘려도 프로젝트 수만큼만 늘어난다.
- 한도는 태평양 자정(한국 17시)에 풀린다. 그 전까지는 음성이 나오지 않는다.

같은 모델을 Vertex AI Standard PayGo로 부르면 공유 용량을 종량제로 사용한다. 무제한을 보장하지 않으며 일시적인 용량 부족이나 순간 요청 증가로 429가 발생할 수 있다. 3.8 flash TTS는 Vertex에서 GA다.

## 결정

- 서비스 계정 키(`GEMINI_VERTEX_SERVICE_ACCOUNT_JSON`) 또는 프로젝트 ID + ADC가 있으면 세 TTS 인스턴스(실시간 답, prefetch, 나레이션 다시 만들기) 모두 Vertex를 먼저 부른다.
- Vertex 429·일시적 5xx는 최대 3회, 지수 백오프와 jitter로 재시도한다. Retry-After와 요청 시간 예산을 존중한다. 실패가 지속되면 기존 AI Studio 예비 키로 이어서 부른다. 400/401/403/404는 재시도하거나 다른 키로 넘기지 않는다.
- 키가 비어 있으면 키 경로는 건너뛴다. Vertex만으로도 돈다.
- 인증은 서비스 계정 키로 cloud-platform 범위 토큰을 받아 Bearer로 붙인다. 토큰은 만료 5분 전까지 재사용한다. FCM, GA와 같은 방식이다.
- 위치는 기본 global. `GEMINI_VERTEX_LOCATION`은 3.8 TTS 지원 위치인 global/us/eu만 허용한다. `X-Vertex-AI-LLM-Request-Type: shared`로 Standard PayGo를 명시한다.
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
- ADC 지원, 인증 오류 비밀값 제거, 잘못된 서비스 계정 설정 시 시작 오류, 프로젝트/모델 경로 검증
- `VertexRetryPolicy`: 일반/스트리밍 공통 최대 3회 시도. 재시도 전에 이전 SSE 연결을 닫고 첫 오디오를 내보낸 뒤에는 재생을 다시 시작하지 않음
- 일반 응답의 첫 후보에 포함된 모든 음성 파트를 순서대로 처리
- 기본 목소리를 Fenrir로 정리. 등장인물 cast voice는 유지
- 명시적으로 켜는 실제 호출 테스트 `VertexTtsLiveTest` 및 `docs/vertex-tts.md` 연결/되돌리기 안내

## 확인 방법

- `./gradlew test --tests '*GeminiTts*'`
- 전체 테스트: 1,024개 중 1,016개 통과, 조건부 8개 건너뜀, 실패 0개. 실제 API 테스트는 별도로 실행했다.
- `q-story-e9d78` 서비스 계정 + ADC로 실제 Java 클라이언트의 일반/스트리밍 Fenrir 생성 성공. 예비 API 키 없이 `backend=vertex` 확인. WAV 241,964 / 261,164 bytes 생성.
- 두 WAV를 Vertex Gemini 4 Hydrogen으로 별도 전사해 한국어 대사만 나오며 영어 말투 지시문이 섞이지 않았음을 확인했다.
- GCP 준비
  - 결제가 연결된 프로젝트에서 Vertex AI API를 켠다.
  - 서비스 계정을 만들고 Vertex AI 사용자(roles/aiplatform.user) 역할을 준다. JSON 키를 받는다.
- 서버 app.env에 `GEMINI_VERTEX_SERVICE_ACCOUNT_JSON`(base64 권장)을 넣고 재시작한다. 부팅 로그에 `gemini-vertex.enabled project=... location=global`이 찍히는지 본다.
- 답 음성을 한 번 만든다. 로그에 `gemini-tts.ok ... backend=vertex`가 찍히는지 본다.
- AI Studio 키가 429인 상태에서도 음성이 나오는지 본다.
