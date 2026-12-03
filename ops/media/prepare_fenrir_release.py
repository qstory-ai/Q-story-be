"""Build a guarded Flyway migration from published, verified recordings."""
import argparse
import json
from pathlib import Path

from qdori_fenrir_audio import PROFILE, DIRECTION


def prepare(source, destination):
    entries = json.loads((source / "published.json").read_text(encoding="utf-8"))
    assert len(entries) == 159 and all(e["passed"] for e in entries)
    assert len({(e["story"], e["slug"]) for e in entries}) == len(entries)
    records = []
    for e in entries:
        snapshot = json.loads((source / f"before-{e['story']}.json").read_text(encoding="utf-8"))
        record = {k: e[k] for k in ("story", "slug", "text", "originalText", "speaker", "integrity")}
        record.update(oldFile="audio/" + e["oldAsset"]["url"].rsplit("/", 1)[1],
                      oldUrl=e["oldAsset"]["url"],
                      oldIntegrity=e["oldAsset"]["integrity"], file="audio/" + e["objectPath"].rsplit("/", 1)[1])
        if "groupId" in e:
            record["index"] = e["index"]
            record["originalSpeaker"] = e["originalSpeaker"]
            if e["groupId"] in {s["id"] for s in snapshot["generatedContent"]["scenes"]}:
                record["sceneId"] = e["groupId"]
            else:
                record["familyId"] = e["groupId"].removeprefix(e["story"] + "-")
        elif "helpSuffix" in e:
            suffix = e["helpSuffix"]
            record["jsonPath"] = ["story", "inviteHelp", e["anchorId"]] + (
                ["continueLine"] if suffix == "continue" else ["steps", str(int(suffix.removeprefix("help-")) - 1)])
        else:
            record["jsonPath"] = ["story", "thinkingFillers", str(int(e["slug"].rsplit("-", 1)[1]) - 1)]
        records.append(record)
    payload = json.dumps(records, ensure_ascii=False, indent=2)
    sql = '''-- 큐돌이 해설·질문 초대·도움말 159개를 같은 Fenrir 음색으로 교체한다.
-- 업로드한 새 파일만 참조하며 기존 파일은 보존한다. 원문/기존 해시가 달라졌으면 전체 트랜잭션을 중단한다.
-- 실제 등장인물과 분기 행동 대사는 유지한다. 이야기 없는 빈 DB와 재실행도 허용한다.
do $migration$
declare
    r jsonb;
    current_asset record;
    current_payload jsonb;
    current_text text;
    json_path text[];
begin
    for r in select value from jsonb_array_elements($recordings$
''' + payload + '''
$recordings$::jsonb) loop
        if not exists (select 1 from public.story where id = r->>'story') then continue; end if;
        select file, integrity into current_asset from public.story_asset
          where story_id = r->>'story' and slug = r->>'slug' and category = 'NARRATION';
        if not found then raise exception 'Missing Fenrir asset: %/%', r->>'story', r->>'slug'; end if;
        if not ((current_asset.file in (r->>'oldFile', r->>'oldUrl') and current_asset.integrity = r->>'oldIntegrity')
             or (current_asset.file = r->>'file' and current_asset.integrity = r->>'integrity')) then
            raise exception 'Fenrir asset changed since review: %/%', r->>'story', r->>'slug';
        end if;
        current_payload := null;
        if r ? 'sceneId' then
            select payload into current_payload from public.story_segment
              where scene_id = r->>'sceneId' and display_order = (r->>'index')::int and kind = 'utterance';
        elsif r ? 'familyId' then
            select payload into current_payload from public.story_fallback_segment
              where family_id = r->>'familyId' and display_order = (r->>'index')::int and kind = 'utterance';
        end if;
        if r ? 'sceneId' or r ? 'familyId' then
            if current_payload is null or current_payload->>'text' is null or current_payload->>'speaker' is null
                or current_payload->>'text' not in (r->>'originalText', r->>'text')
                or current_payload->>'speaker' not in (r->>'originalSpeaker', r->>'speaker') then
                raise exception 'Fenrir script changed since review: %/%', r->>'story', r->>'slug';
            end if;
            if r->>'speaker' = 'GUIDE' and r ? 'sceneId' then
                update public.story_segment set
                    payload = payload || jsonb_build_object('speaker', 'GUIDE', 'text', r->>'text'),
                    narration_text = r->>'text'
                  where scene_id = r->>'sceneId' and display_order = (r->>'index')::int;
            end if;
        else
            select array_agg(value order by ordinality) into json_path
              from jsonb_array_elements_text(r->'jsonPath') with ordinality;
            select package_extras #>> json_path into current_text from public.story where id = r->>'story';
            if current_text is null or current_text not in (r->>'originalText', r->>'text') then
                raise exception 'Fenrir helper changed since review: %/%', r->>'story', r->>'slug';
            end if;
            update public.story set package_extras = jsonb_set(package_extras, json_path, to_jsonb(r->>'text'))
              where id = r->>'story' and current_text is distinct from r->>'text';
        end if;
        update public.story_asset set file = r->>'file', integrity = r->>'integrity',
            rendered_voice = 'Fenrir', rendered_at = now()
          where story_id = r->>'story' and slug = r->>'slug'
            and (file is distinct from r->>'file' or rendered_voice is distinct from 'Fenrir');
    end loop;
    if exists (select 1 from public.story s where s.id in ('HG', 'SLEEP') and
        (select count(*) from public.story_cast c where c.story_id = s.id and c.cast_tag in ('GUIDE', 'NARRATOR')) <> 2) then
        raise exception 'Fenrir migration requires both GUIDE and NARRATOR casts';
    end if;
    update public.story_cast set voice = 'Fenrir', display_name = '큐돌이',
        profile = $profile$''' + PROFILE + '''$profile$,
        direction = $direction$''' + DIRECTION + '''$direction$
      where story_id in ('HG', 'SLEEP') and cast_tag in ('GUIDE', 'NARRATOR');
    insert into public.story_persona (id, story_id, cast_tag, speaker_id, role, age_band,
        personality_traits, personality_one_liner, speech_endings, speech_catchphrases, sentence_length_bias,
        emotion_range_allowed, emotion_cap_note, voice_texture, appearance_facts, relationships,
        knowledge_knows, knowledge_does_not_know, knowledge_never_reveals_first, same_person_key)
    select gen_random_uuid(), s.id, 'GUIDE', s.id || '-SPK-GUIDE', 'guide', '아이와 함께 읽는 또래 느낌의 안내자',
        '["다정함", "호기심", "장난기"]'::jsonb, '아이와 책을 함께 보고 자유로운 질문과 생각을 나누는 큐돌이',
        '["~해", "~볼까?"]'::jsonb, '[]'::jsonb, 'SHORT', '["호기심", "다정함", "즐거움"]'::jsonb,
        '정답을 강요하거나 겁을 주지 않는다', '["밝음", "따뜻함", "앳됨"]'::jsonb, '[]'::jsonb, '[]'::jsonb,
        '["아이가 지금까지 읽은 장면"]'::jsonb, '["아이의 말하지 않은 생각이나 경험"]'::jsonb,
        '["결말과 반전 요소를 해당 장면 전에 말하지 않는다"]'::jsonb, null
      from public.story s where s.id in ('HG', 'SLEEP')
    on conflict (story_id, cast_tag) do nothing;
    if exists (select 1 from public.story_anchor where story_id = 'HG'
        and id in ('HG-Q-A', 'HG-Q-B', 'HG-Q-C') and primary_speaker_id not in ('HG-SPK-GRETEL', 'HG-SPK-GUIDE')) then
        raise exception 'HG companion speaker changed since review';
    end if;
    update public.story_anchor set primary_speaker_id = 'HG-SPK-GUIDE', allowed_speaker_ids =
        case when allowed_speaker_ids @> '["HG-SPK-GUIDE"]'::jsonb then allowed_speaker_ids
             else allowed_speaker_ids || '["HG-SPK-GUIDE"]'::jsonb end
      where story_id = 'HG' and id in ('HG-Q-A', 'HG-Q-B', 'HG-Q-C');
    update public.story set cast_version = cast_version || '-qdori-all-fenrir-v1'
      where id in ('HG', 'SLEEP') and cast_version not like '%-qdori-all-fenrir-v1';
end
$migration$;
'''
    destination.write_text(sql, encoding="utf-8")
    print(f"Prepared {len(records)} guarded replacements: {destination.name}")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--source", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    args = p.parse_args()
    prepare(args.source, args.output)
