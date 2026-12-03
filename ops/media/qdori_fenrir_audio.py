"""Prepare, transcribe and publish immutable Qdori recordings. Never edits the DB.

python ops/media/qdori_fenrir_audio.py --env-file PATH --output DIR [--limit 3]
python ops/media/qdori_fenrir_audio.py --env-file PATH --output DIR --upload
The first run snapshots public content. Subsequent runs resume that exact script.
Review every flagged transcript before publishing; original recordings are retained.
"""
import argparse
import base64
import concurrent.futures
import difflib
import hashlib
import io
import json
import os
import pathlib
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
import wave
from vertex_api import VertexApi, text_output

MODEL = "gemini-3.8-flash-tts"
VOICE = "Fenrir"
PROFILE = ("Qdori, a warm, playful Korean reading friend and storyteller for children. "
           "Keep the same bright, youthful Fenrir vocal identity in narration and conversation. "
           "Sound friendly and natural, never like an adult teacher.")
DIRECTION = ("Speak warmly and clearly in natural Korean at an unhurried pace. "
             "Use gentle curiosity and small, playful changes in expression. "
             "Keep suspense gentle. Preserve the same vocal identity throughout. "
             "Read only the supplied dialogue exactly; do not speak any instructions.")
STYLE = PROFILE + " " + DIRECTION


def request_json(url, body=None, headers=None):
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode()
    request = urllib.request.Request(url, data=data, headers=headers or {})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            if error.code not in (429, 500, 502, 503, 504) or attempt == 3:
                raise RuntimeError(f"Provider HTTP {error.code}") from None
            time.sleep(10 * (attempt + 1))


def save(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def collect(output):
    path = output / "input.json"
    if path.exists():
        rows = json.loads(path.read_text(encoding="utf-8"))
        add_invite_help(rows, output)
        save(path, rows)
        return rows
    rows = []
    for story in ("SLEEP", "HG"):
        package = request_json(f"https://dev.api.qstory.ai.kr/v1/stories/{story}/content")
        production = request_json(f"https://demo.api.qstory.ai.kr/v1/stories/{story}/content")
        for group in ("scenes", "fallbacks"):
            assert {g["id"]: g for g in package["generatedContent"][group] if not g["id"].startswith("LIVE_")} == {
                g["id"]: g for g in production["generatedContent"][group] if not g["id"].startswith("LIVE_")
            }, "Environments have different scripts"
        save(output / f"before-{story}.json", package)
        assets = {a["slug"]: a for a in package["packageData"]["assets"]}
        groups = package["generatedContent"]["scenes"] + package["generatedContent"]["fallbacks"]
        for group in groups:
            if group["id"].startswith("LIVE_"):
                continue  # Live branches use on-demand TTS with the new narrator cast.
            stem = group["id"].removeprefix(story + "-").lower().replace("_", "-")
            for index, segment in enumerate(group["segments"]):
                invite = story == "HG" and segment.get("role", "").startswith("QUESTION_INVITE:")
                if segment.get("kind") != "utterance" or not (segment.get("speaker") == "NARRATOR" or invite):
                    continue
                slug = f"{stem}-{index + 1:03}"
                text = segment["text"]
                if invite:
                    text = text.replace("우린 이 집에 처음 왔어.", "남매는 이 집에 처음 왔어.")
                rows.append(dict(story=story, storySlug=package["packageData"]["story"]["slug"],
                                 slug=slug, groupId=group["id"], index=index, text=text,
                                 originalText=segment["text"], originalSpeaker=segment["speaker"],
                                 speaker="GUIDE" if invite else "NARRATOR", oldAsset=assets[slug]))
        for index, text in enumerate(package["packageData"]["story"].get("thinkingFillers", []), 1):
            slug = f"dialogue-thinking-{index}"
            rows.append(dict(story=story, storySlug=package["packageData"]["story"]["slug"], slug=slug,
                             text=text, originalText=text, speaker="GUIDE", oldAsset=assets[slug]))
    add_invite_help(rows, output)
    save(path, rows)
    return rows


def guide_text(text):
    return (text.replace("우리를", "남매를").replace("우리는", "남매는")
            .replace("우리 쪽", "남매 쪽")
            .replace("집에도 돌아가고 싶잖아", "집에도 돌아가고 싶어 해"))


def add_invite_help(rows, output):
    """Include fixed help lines, which take precedence over live companion TTS."""
    package = json.loads((output / "before-HG.json").read_text(encoding="utf-8"))["packageData"]
    assets = {a["slug"]: a for a in package["assets"]}
    existing = {(r["story"], r["slug"]) for r in rows}
    for anchor, help_lines in package["story"].get("inviteHelp", {}).items():
        lines = [(f"help-{index}", text) for index, text in enumerate(help_lines["steps"], 1)]
        if help_lines.get("continueLine"):
            lines.append(("continue", help_lines["continueLine"]))
        for suffix, text in lines:
            slug = f"dialogue-{anchor}-{suffix}"
            if ("HG", slug) not in existing:
                rows.append(dict(story="HG", storySlug=package["story"]["slug"], slug=slug,
                                 text=guide_text(text), originalText=text, speaker="GUIDE",
                                 oldAsset=assets[slug], anchorId=anchor, helpSuffix=suffix))


def normalized(text):
    return re.sub(r"[^가-힣a-z0-9]", "", text.lower())


def review(entry, api):
    """Independent ASR with a name glossary, without showing the expected script."""
    response = api.generate("gemini-4-hydrogen", {"contents": [{"role": "user", "parts": [{"text":
            "Transcribe ALL audible speech exactly in its original language, including English instructions if spoken. "
            "Korean proper names in this book: 단이, 두두, 헨젤, 그레텔. Do not infer missing words or rewrite. Return only the transcript."},
            {"inlineData": {"mimeType": "audio/mpeg", "data": base64.b64encode(pathlib.Path(entry["path"]).read_bytes()).decode()}}]}]})
    transcript = text_output(response)
    ratio = difflib.SequenceMatcher(None, normalized(entry["text"]), normalized(transcript)).ratio()
    return {**entry, "reviewModel": "gemini-4-hydrogen", "reviewTranscript": transcript,
            "reviewSimilarity": round(ratio, 4), "passed": normalized(entry["text"]) == normalized(transcript)}


def render(row, output, api):
    style = STYLE + (" " + row["pronunciationDirection"] if row.get("pronunciationDirection") else "")
    identity_parts = [MODEL, VOICE, style, row["text"]]
    if row.get("revision"):
        identity_parts.append(row["revision"])
    identity = json.dumps(identity_parts, ensure_ascii=False)
    fingerprint = hashlib.sha256(identity.encode()).hexdigest()[:16]
    stem = f"{row['story']}-{row['slug']}-{fingerprint}"
    wav = output / f"{stem}.wav"
    mp3 = output / f"{stem}.mp3"
    result_path = output / f"{stem}.json"
    if result_path.exists():
        cached = json.loads(result_path.read_text(encoding="utf-8"))
        digest = "sha256-" + base64.b64encode(hashlib.sha256(mp3.read_bytes()).digest()).decode()
        if cached["integrity"] != digest:
            raise RuntimeError("Cached audio checksum differs")
        return cached
    if not wav.exists():
        body = {"contents": [{"role": "user", "parts": [{"text": row["text"], "speechMetadata": {"style": style}}]}],
                "generationConfig": {"responseModalities": ["AUDIO"], "speechConfig": {"voiceConfig": {"voice": VOICE}}}}
        response = api.generate(MODEL, body)
        blocks = [part.get("inlineData", {}) for part in response.get("candidates", [{}])[0].get("content", {}).get("parts", [])]
        encoded = next((b["data"] for b in blocks if b.get("data")), None)
        if not encoded:
            raise RuntimeError("Provider returned no audio")
        audio = base64.b64decode(encoded)
        if not audio.startswith(b"RIFF"):
            buffer = io.BytesIO()
            with wave.open(buffer, "wb") as w:
                w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000); w.writeframes(audio)
            audio = buffer.getvalue()
        wav.write_bytes(audio)
    subprocess.run(["ffmpeg", "-y", "-v", "error", "-i", str(wav), "-af",
                    "loudnorm=I=-17:TP=-1.5:LRA=11", "-ar", "24000", "-ac", "1",
                    "-c:a", "libmp3lame", "-b:a", "96k", str(mp3)], check=True, capture_output=True)
    probe = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "json", str(mp3)],
                           check=True, capture_output=True, text=True)
    duration = float(json.loads(probe.stdout)["format"]["duration"])
    response = api.generate("gemini-4-hydrogen", {
        "contents": [{"role": "user", "parts": [{"text": "Transcribe ALL audible speech exactly, including any English before or after Korean. Keep the original languages. Do not translate or omit words. Return only the transcript."},
                                {"inlineData": {"mimeType": "audio/mpeg", "data": base64.b64encode(mp3.read_bytes()).decode()}}]}],
        })
    transcript = text_output(response)
    ratio = difflib.SequenceMatcher(None, normalized(row["text"]), normalized(transcript)).ratio()
    digest = hashlib.sha256(mp3.read_bytes()).digest()
    entry = {**row, "voice": VOICE, "model": MODEL, "backend": "vertex", "profile": PROFILE, "direction": DIRECTION,
             "transcript": transcript, "similarity": round(ratio, 4), "duration": duration,
             "bytes": mp3.stat().st_size, "path": str(mp3), "fingerprint": fingerprint,
             "objectPath": f"{row['storySlug']}/audio/qdori-fenrir-{row['slug']}-{digest.hex()[:12]}.mp3",
             "integrity": "sha256-" + base64.b64encode(digest).decode(),
             "passed": ratio >= 0.94 and not re.search(r"[a-zA-Z]", transcript) and 0.4 < duration < max(12, len(row["text"]) * 0.6)}
    save(result_path, entry)
    return entry


def upload(entry, env):
    base = env["SUPABASE_URL"].rstrip("/")
    bucket = env.get("SUPABASE_STORY_AUDIO_BUCKET", "qstory-story-audio")
    url = f"{base}/storage/v1/object/public/{bucket}/{entry['objectPath']}"
    data = pathlib.Path(entry["path"]).read_bytes()
    try:
        with urllib.request.urlopen(url, timeout=30) as response:
            assert response.read() == data, "Existing object differs"
    except urllib.error.HTTPError as error:
        if error.code not in (400, 404):
            raise RuntimeError(f"Storage HTTP {error.code}") from None
        req = urllib.request.Request(f"{base}/storage/v1/object/{bucket}/{entry['objectPath']}", data=data, method="POST",
                                     headers={"Authorization": "Bearer " + env["SUPABASE_SERVICE_ROLE_KEY"],
                                              "Content-Type": "audio/mpeg", "Cache-Control": "max-age=31536000", "x-upsert": "false"})
        with urllib.request.urlopen(req, timeout=60) as response:
            assert 200 <= response.status < 300
        with urllib.request.urlopen(url, timeout=30) as response:
            assert response.read() == data, "Public object checksum differs"
    return {**entry, "url": url}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--env-file", type=pathlib.Path, required=True)
    parser.add_argument("--output", type=pathlib.Path, required=True)
    parser.add_argument("--limit", type=int)
    parser.add_argument("--workers", type=int, default=3)
    parser.add_argument("--project", default=os.getenv("GEMINI_VERTEX_PROJECT_ID"))
    parser.add_argument("--credentials", default=os.getenv("GOOGLE_APPLICATION_CREDENTIALS"))
    parser.add_argument("--upload", action="store_true")
    parser.add_argument("--review", action="store_true", help="Recheck non-exact transcripts using independent ASR")
    parser.add_argument("--retry-failed", action="store_true", help="Generate a new take of flagged clips; keep earlier takes")
    args = parser.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    args.output.mkdir(parents=True, exist_ok=True)
    env = {}
    for line in args.env_file.read_text(encoding="utf-8-sig").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            k, v = line.split("=", 1); env[k.strip()] = v.strip().strip("\"'")
    rows = collect(args.output)
    if args.retry_failed:
        manifest = json.loads((args.output / "manifest.json").read_text(encoding="utf-8"))
        flagged = {(e["story"], e["slug"]) for e in manifest if not e["passed"]}
        for row in rows:
            if (row["story"], row["slug"]) in flagged:
                row["revision"] = row.get("revision", 0) + 1
        save(args.output / "input.json", rows)
    api = VertexApi(args.project or env.get("GEMINI_VERTEX_PROJECT_ID"), args.credentials,
                    env.get("GEMINI_VERTEX_SERVICE_ACCOUNT_JSON"))
    if args.review:
        entries = json.loads((args.output / "manifest.json").read_text(encoding="utf-8"))
        candidates = [(pathlib.Path(e["path"]).with_suffix(".json"), e) for e in entries]
        candidates = [(p, e) for p, e in candidates if e["similarity"] < 1 and "reviewTranscript" not in e]
        if args.limit:
            candidates = candidates[:args.limit]
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
            pending = {pool.submit(review, entry, api): path for path, entry in candidates}
            for future in concurrent.futures.as_completed(pending):
                entry = future.result(); save(pending[future], entry)
                print(json.dumps({k: entry[k] for k in ("story", "slug", "text", "reviewTranscript", "passed")}, ensure_ascii=False), flush=True)
        entries = [json.loads(pathlib.Path(e["path"]).with_suffix(".json").read_text(encoding="utf-8")) for e in entries]
        save(args.output / "manifest.json", entries)
        return
    if args.limit:
        rows = rows[:args.limit]
    print(f"Preparing {len(rows)} clips with {MODEL}/{VOICE}", flush=True)
    entries = []
    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        pending = {pool.submit(render, row, args.output, api): row for row in rows}
        for future in concurrent.futures.as_completed(pending):
            row = pending[future]
            try:
                entry = future.result(); entries.append(entry)
                print(f"{len(entries)}/{len(rows)} {'PASS' if entry['passed'] else 'REVIEW'} {row['story']}/{row['slug']} {entry['similarity']}", flush=True)
            except Exception as error:
                print(f"FAIL {row['story']}/{row['slug']} {type(error).__name__}: {str(error)[:100]}", flush=True)
    entries.sort(key=lambda e: (e["story"], e["slug"]))
    save(args.output / "manifest.json", entries)
    if len(entries) != len(rows) or any(not e["passed"] for e in entries):
        raise SystemExit("Incomplete or flagged recordings: review before publishing")
    if args.upload:
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
            entries = list(pool.map(lambda e: upload(e, env), entries))
        save(args.output / "published.json", entries)
        print(f"Published and checksum-verified {len(entries)} immutable objects", flush=True)


if __name__ == "__main__":
    main()
