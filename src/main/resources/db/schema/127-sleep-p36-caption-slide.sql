-- 12-02 QA. p36 그림을 다리가 상자 안에 숨은 그림으로 바꿨는데 자막은 "둘은 발로 마룻바닥을 밀었어"였다.
-- 그림과 맞게 배가 미끄러져 나가는 문장으로 바꾸고 그 줄 낭독도 새로 녹음한 파일로 바꾼다.
-- 행이 아직 예전 값일 때만 바꾼다.
update public.story_segment
set payload = jsonb_set(payload, '{text}', to_jsonb('노란 발끝이 소파섬 쪽으로 펄럭였어. 상자 배가 마룻바닥 위로 미끄러져 나아갔어. 스윕, 스윕.'::text)),
    narration_text = '노란 발끝이 소파섬 쪽으로 펄럭였어. 상자 배가 마룻바닥 위로 미끄러져 나아갔어. 스윕, 스윕.'
where id = '96ea2b23-53bb-45f5-909a-6adf39d2e52f'
  and payload->>'text' = '노란 발끝이 소파섬 쪽으로 펄럭였어. 둘은 발로 마룻바닥을 밀었어. 스윕, 스윕.';

update public.story_asset
set file = 'audio/sleep-narrator-5760c580e7eb.mp3',
    integrity = 'sha256-gfXPJfaafu98XaJGD2xA8Rg5TvnqWSsBIz02P7EEh9k='
where story_id = 'SLEEP' and slug = 'f11-002'
  and file = 'audio/sleep-narrator-a7c7d5021f6d.mp3';
