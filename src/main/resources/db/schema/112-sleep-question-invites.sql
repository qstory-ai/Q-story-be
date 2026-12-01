-- 노션 파일럿의 DURING PROMPT는 기존 질문초대다. 원본 segment 순서를 바꾸지 않고 끝에 붙여 녹음 slug를 보존한다.
alter table public.story_anchor add column if not exists conversation_only boolean not null default false;

insert into public.story_anchor
    (id, story_id, scene_id, slot, summary, primary_speaker_id, allowed_speaker_ids,
     stt_keywords, default_fallback_family_id, default_rejoin_at, forbidden_knowledge, live_branch_generation, conversation_only)
select v.id, 'SLEEP', v.scene_id, v.slot, v.summary, 'SLEEP-SPK-GUIDE', '["SLEEP-SPK-GUIDE"]'::jsonb,
       '["단이", "두두", "잠", "깃발"]'::jsonb, null, v.next_scene, '[]'::jsonb, false, true
from (values
    ('SLEEP-Q-A', 'SLEEP-F04', 'A', '잠자기 전 경험을 자유롭게 나누는 질문초대', 'SLEEP-F05'),
    ('SLEEP-Q-B', 'SLEEP-F08', 'B', '종이 깃발이 떨어진 장면에서 다른 방법을 상상하는 질문초대', 'SLEEP-F09')
) as v(id, scene_id, slot, summary, next_scene)
join public.story_scene s on s.id = v.scene_id and s.story_id = 'SLEEP'
on conflict (id) do nothing;

with invitations(scene_id, slot, prompt) as (values
    ('SLEEP-F04', 'A', '너도 자야 하는데 더 놀고 싶었던 적 있어?'),
    ('SLEEP-F08', 'B', '종이 깃발이 자꾸 떨어지네. 너라면 어떻게 해 보고 싶어?')
), positions as (
    select i.*, (select max(display_order) from public.story_segment where scene_id = i.scene_id) as last_order,
        (select payload->>'id' from public.story_segment where scene_id = i.scene_id and kind = 'visual'
         order by display_order desc limit 1) as visual_id
    from invitations i join public.story_scene s on s.id = i.scene_id and s.story_id = 'SLEEP'
    where not exists (select 1 from public.story_segment g where g.scene_id = i.scene_id
                      and g.kind = 'interaction' and g.payload->>'slot' = i.slot)
)
insert into public.story_segment(id, scene_id, display_order, is_branch_point, kind, payload)
select gen_random_uuid(), p.scene_id, p.last_order + v.ordinal, v.ordinal = 2, v.kind,
    case when v.ordinal = 1 then jsonb_build_object('visualId', p.visual_id, 'speaker', 'GUIDE',
         'role', 'QUESTION_INVITE:' || p.slot, 'text', p.prompt)
    else jsonb_build_object('visualId', p.visual_id, 'slot', p.slot) end
from positions p cross join (values (1, 'utterance'), (2, 'interaction')) v(ordinal, kind);

-- 공개 시점은 장면 진입 기준이다. 읽기 후 인터뷰·창작에서는 전체 원작을 사용할 수 있다.
update public.story set package_extras = jsonb_set(
    coalesce(package_extras, '{}'::jsonb), '{story}', coalesce(package_extras->'story', '{}'::jsonb) ||
    '{"knowledgeBoundaries":[
        {"revealSceneId":"SLEEP-F05","fact":"두두가 서서 잠을 자려 한다는 사실","hintTerms":["서서 자","서서 잠"]},
        {"revealSceneId":"SLEEP-F07","fact":"단이가 결국 잠든다는 사실","hintTerms":["단이가 잠들","단이는 잠들"]},
        {"revealSceneId":"SLEEP-F09","fact":"두두가 양말로 깃발을 만든다는 해결책. 양말·발에 끼우는 물건을 정답 힌트로 먼저 꺼내지 않는다.","hintTerms":["양말"]},
        {"revealSceneId":"SLEEP-F11","fact":"곰을 구하는 모험과 이야기의 결말","hintTerms":["곰을 구","곰을 도와"]}
    ],"inviteHelp":{
        "SLEEP-Q-A":{"steps":["더 하고 싶었던 놀이를 떠올려 봐. 생각나지 않으면 그냥 넘어가도 괜찮아."],"continueLine":"단이와 두두의 이야기를 이어서 볼까?"},
        "SLEEP-Q-B":{"steps":["색종이가 자꾸 떨어지고 있어. 네가 떠올린 물건이나 방법을 말해 줘도 좋아."],"continueLine":"두두는 어떤 생각을 했는지 이어서 볼까?"}
    }}'::jsonb)
where id = 'SLEEP';

update public.story set package_extras = jsonb_set(package_extras, '{reportCopy,anchors}',
    coalesce(package_extras->'reportCopy'->'anchors', '{}'::jsonb) ||
    '{"SLEEP-Q-A":{"topic":"잠자리 경험","focusTopic":"자기 경험 연결","sceneTitle":"비밀 부탁","reportImageAssetId":"p15","conversationTopic":"잠들기 전 더 놀고 싶었던 경험"},
      "SLEEP-Q-B":{"topic":"깃발 만들기","focusTopic":"다른 방법 상상","sceneTitle":"팔랑, 툭","reportImageAssetId":"p28","conversationTopic":"떨어지는 깃발을 붙이는 새로운 방법"}}'::jsonb)
where id = 'SLEEP' and package_extras->'reportCopy' is not null;
