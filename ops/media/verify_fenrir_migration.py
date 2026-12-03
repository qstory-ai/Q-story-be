"""Exercise the audio migration against public story snapshots in a disposable PostgreSQL 16 container."""
import argparse
import json
from pathlib import Path
import subprocess
import time
import uuid


def literal(value):
    if value is None:
        return "null"
    if isinstance(value, (dict, list)):
        return "'" + json.dumps(value, ensure_ascii=False).replace("'", "''") + "'::jsonb"
    if isinstance(value, int):
        return str(value)
    return "'" + value.replace("'", "''") + "'"


def verify(source, migration):
    container = "qstory-fenrir-verify-" + uuid.uuid4().hex[:8]
    subprocess.run(["docker", "run", "--rm", "-d", "--name", container, "-e", "POSTGRES_HOST_AUTH_METHOD=trust",
                    "postgres:16-alpine"], check=True, capture_output=True)

    def sql(statement, ok=True):
        result = subprocess.run(["docker", "exec", "-i", container, "psql", "-U", "postgres", "-X", "-qAt",
                                 "-v", "ON_ERROR_STOP=1"], input=statement.encode("utf-8"), capture_output=True)
        if ok and result.returncode:
            raise RuntimeError(result.stderr.decode("utf-8"))
        if not ok:
            assert result.returncode != 0 and b"changed since review" in result.stderr, result.stderr
        return result.stdout.decode("utf-8").strip()

    try:
        for _ in range(30):
            if subprocess.run(["docker", "exec", container, "pg_isready", "-U", "postgres"], capture_output=True).returncode == 0:
                break
            time.sleep(1)
        schema = '''create table story(id text primary key, cast_version text, package_extras jsonb);
create table story_asset(story_id text, slug text, category text, file text, integrity text, rendered_voice text, rendered_at timestamptz);
create table story_cast(story_id text, cast_tag text, voice text, display_name text, profile text, direction text);
create table story_segment(scene_id text, display_order int, kind text, payload jsonb, narration_text text);
create table story_fallback_segment(family_id text, display_order int, kind text, payload jsonb);
create table story_anchor(id text, story_id text, primary_speaker_id text, allowed_speaker_ids jsonb);
'''
        schema += (migration.parent / "042-story-persona.sql").read_text(encoding="utf-8")
        sql(schema)
        script = migration.read_text(encoding="utf-8")
        sql(script)
        print("PASS empty database")
        inserts = []

        def insert(table, values):
            inserts.append(f"insert into {table} values ({','.join(literal(v) for v in values)});")

        for story in ("SLEEP", "HG"):
            snapshot = json.loads((source / f"before-{story}.json").read_text(encoding="utf-8"))
            data = snapshot["packageData"]
            insert("story", [story, data["cast"]["castVersion"], {"story": data["story"]}])
            for tag, cast in data["cast"]["speakers"].items():
                insert("story_cast", [story, tag, cast["voice"], cast["displayName"], cast["profile"], cast["direction"]])
            for asset in data["assets"]:
                url = asset["url"]
                file = url.split(f"/{data['story']['slug']}/", 1)[-1]
                # Legacy SLEEP thinking clips store full public URLs, not relative paths.
                if story == "SLEEP" and asset["slug"].startswith("dialogue-thinking-"):
                    file = url
                insert("story_asset", [story, asset["slug"], asset["category"], file, asset["integrity"], None, None])
            for scene in snapshot["generatedContent"]["scenes"]:
                for index, segment in enumerate(scene["segments"]):
                    insert("story_segment", [scene["id"], index, segment["kind"], segment, segment.get("text")])
            for family in snapshot["generatedContent"]["fallbacks"]:
                for index, segment in enumerate(family["segments"]):
                    insert("story_fallback_segment", [family["id"].removeprefix(story + "-"), index, segment["kind"], segment])
            for anchor, a in data["routeContext"]["anchors"].items():
                insert("story_anchor", [anchor, story, a["primarySpeakerId"], a["allowedSpeakerIds"]])
        sql("\n".join(inserts))
        tables = ["story", "story_cast", "story_asset", "story_segment", "story_fallback_segment", "story_anchor", "story_persona"]

        def dump():
            return sql("\n".join(f"select coalesce(jsonb_agg(to_jsonb(t) order by to_jsonb(t)::text),'[]'::jsonb) from {t} t;" for t in tables))

        baseline = dump()
        characters = sql("select jsonb_agg(to_jsonb(c) order by story_id,cast_tag) from story_cast c where cast_tag not in ('GUIDE','NARRATOR');")
        # Fail late in the loop and ensure PostgreSQL rolls back earlier replacements.
        sql("update story_asset set integrity='changed' where story_id='SLEEP' and slug='f12-005';")
        corrupt = dump()
        sql(script, ok=False)
        assert dump() == corrupt
        print("PASS changed asset rejects atomically")
        sql("truncate " + ",".join(tables) + " cascade;" + "\n".join(inserts))
        sql("update story_segment set payload=jsonb_set(payload,'{text}','\"changed\"') where scene_id='SLEEP-F12' and display_order=4;")
        corrupt = dump()
        sql(script, ok=False)
        assert dump() == corrupt
        print("PASS changed script rejects atomically")
        sql("truncate " + ",".join(tables) + " cascade;" + "\n".join(inserts))
        assert dump() == baseline
        sql(script)
        assert sql("select count(*) from story_asset where rendered_voice='Fenrir';") == '159'
        assert sql("select count(*) from story_cast where cast_tag in ('GUIDE','NARRATOR') and voice='Fenrir';") == '4'
        assert sql("select count(*) from story_anchor where story_id='HG' and primary_speaker_id='HG-SPK-GUIDE';") == '3'
        assert sql("select count(*) from story_segment where scene_id like 'HG-%' and payload->>'role' like 'QUESTION_INVITE:%' and payload->>'speaker'='GUIDE';") == '3'
        assert sql("select jsonb_agg(to_jsonb(c) order by story_id,cast_tag) from story_cast c where cast_tag not in ('GUIDE','NARRATOR');") == characters
        assert sql("select count(*) from story_persona where cast_tag='GUIDE';") == '2'
        updated = dump()
        sql(script)
        assert dump() == updated
        print("PASS 159 assets, four Qdori casts, three invitations, two guide personas; characters unchanged; repeat is idempotent")
    finally:
        subprocess.run(["docker", "stop", container], check=True, capture_output=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--migration", type=Path, required=True)
    args = parser.parse_args()
    verify(args.source, args.migration)
