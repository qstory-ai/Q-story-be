# Vertex AI Standard PayGo 음성 연결

큐스토리의 실시간 답변, 일반/스트리밍 낭독, 선택지 음성 미리 만들기와 관리자 재녹음이 같은 Vertex 설정을 사용한다. 모델은 `gemini-3.8-flash-tts`, 기본 음성은 `Fenrir`다. 동화 등장인물의 개별 cast voice는 유지한다.

## Google Cloud 설정

- 사용할 프로젝트에 결제를 연결하고 `aiplatform.googleapis.com` API를 활성화한다.
- 서버 서비스 계정에 해당 프로젝트의 `roles/aiplatform.user`를 부여한다.
- 기본 위치는 `global`이며 TTS가 지원하는 `us`, `eu`도 선택할 수 있다.
- 요청에 `X-Vertex-AI-LLM-Request-Type: shared`를 붙여 Standard PayGo 공유 용량을 사용한다. 별도 예약 용량 구매는 필요하지 않다. 429/일시적 5xx에는 제한된 지수 백오프를 적용한다.

## 로컬 인증

PowerShell 예시:

```powershell
$env:GEMINI_VERTEX_PROJECT_ID = 'q-story-e9d78'
$env:GEMINI_VERTEX_LOCATION = 'global'
$env:GOOGLE_APPLICATION_CREDENTIALS = 'D:/path/to/service-account.json'
```

Google 인증 라이브러리가 ADC를 읽고 액세스 토큰을 자동 갱신한다. JSON 파일 내용이나 토큰을 Git/로그에 넣지 않는다.

## 가비아 서버

`/opt/qstory/app.env`의 비밀변수에 다음을 설정하고 앱을 무중단 재시작한다.

```dotenv
GEMINI_VERTEX_PROJECT_ID=q-story-e9d78
GEMINI_VERTEX_LOCATION=global
GEMINI_VERTEX_SERVICE_ACCOUNT_JSON=<서비스 계정 JSON을 base64로 변환한 한 줄>
GEMINI_TTS_MODEL=gemini-3.8-flash-tts
GEMINI_NARRATION_TTS_MODEL=gemini-3.8-flash-tts
GEMINI_TTS_VOICE=Fenrir
```

기존 Developer API 키를 남기면 Vertex의 일시적 실패가 지속될 때만 예비 경로로 사용한다. Vertex만 쓰려면 `GEMINI_API_KEY`, `GEMINI_API_KEY_FALLBACK`, `GEMINI_TTS_PREFETCH_API_KEY`를 비운다. 정상 Vertex 호출은 이 키들을 사용하지 않는다.

## 검증

인증이 준비된 로컬에서 실제 서버 클라이언트의 일반 생성과 스트리밍을 검증한다. 아래 테스트는 명시적으로 켰을 때만 **유료 TTS 호출 두 번**을 수행하며 Developer API로 넘어가지 않는다.

```powershell
$env:QSTORY_VERTEX_SMOKE_TEST = 'true'
./gradlew.bat test --tests '*VertexTtsLiveTest' --rerun-tasks --no-daemon
Remove-Item Env:QSTORY_VERTEX_SMOKE_TEST
```

결과는 `build/vertex-smoke/fenrir-buffered.wav`, `fenrir-streaming.wav`에 저장된다. 일반 CI는 이 테스트를 건너뛴다.

배포 후 `gemini-vertex.enabled project=q-story-e9d78 location=global`과 실제 요청의 `gemini-tts.ok ... backend=vertex`를 확인한다. 403은 API 활성화/결제/IAM 권한을, 429는 공유 용량·요청 밀도를 확인한다. 429를 일일 할당량 소진으로 단정하지 않는다.

되돌릴 때는 Vertex 서비스 계정/프로젝트 변수를 모두 비우고 기존 Developer API 키가 남아 있는지 확인한 뒤 재시작한다.

## 근거

- [Gemini TTS 요청·음성 형식](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/text-to-speech/overview)
- [Standard PayGo와 429](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/standard-paygo)
- [shared 요청 헤더](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/provisioned-throughput/use-provisioned-throughput)
