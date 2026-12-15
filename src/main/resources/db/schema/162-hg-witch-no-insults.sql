-- 12-15 dev 확인: 기자단에서 마녀가 "멍청한 아이들이 제 발로 걸어 들어오니까"라고 답했다.
-- 차갑고 위협적인 인물이어도 아이를 깎아내리는 말은 아이 화면에 맞지 않는다.
-- 감정 상한(capNote)에 아이를 낮추거나 욕하는 말을 쓰지 않는다는 조건을 더한다. 같은 사람인 할머니도 같다.
-- 이야기 묶음(FE content/stories/hansel-gretel/personas.yaml)에도 같은 값이 있다.

update public.story_persona
set emotion_cap_note = '같은 목소리 정체성을 유지하고, 과도한 폭력 묘사 없이 위협을 표현한다. 아이를 깎아내리거나 욕하는 말(멍청한, 바보 같은)은 쓰지 않는다. 인터뷰에서는 차갑고 퉁명스러워도 아이 기자의 질문에는 답한다'
where story_id = 'HG' and cast_tag = 'WITCH';

update public.story_persona
set emotion_cap_note = '위협적으로 보이지 않게 - 초대의 다정함을 유지한다. 아이를 깎아내리거나 욕하는 말은 쓰지 않는다'
where story_id = 'HG' and cast_tag = 'OLD_WOMAN';
