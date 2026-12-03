"""Run against the dedicated, network-isolated QA PostgreSQL container."""
from pathlib import Path
import subprocess

CONTAINER = "qstory-qa07-art-pg"
ROOT = Path(__file__).resolve().parents[3]
migration = (ROOT / "src/main/resources/db/schema/135-sleep-bear-rescue-art.sql").read_text(encoding="utf-8")


def sql(text):
    result = subprocess.run(["docker", "exec", "-i", CONTAINER, "psql", "-U", "postgres", "-v", "ON_ERROR_STOP=1", "-At"],
                            input=text, text=True, encoding="utf-8", capture_output=True, check=True)
    return result.stdout.strip()


sql("CREATE TABLE story_asset(story_id text, slug text, file text, integrity text);")
sql(migration)  # Empty DB is safe.
sql("""
INSERT INTO story_asset VALUES
('SLEEP','p05','illustrations/sleep-p05-dyn1.webp','sha256-/e2r8R+9wS8mCczSqbQE2ZJ4ALV2kUUdl8L5r3tK+Cw='),
('SLEEP','p06','illustrations/sleep-p06-dyn1.webp','sha256-HrG+AfWiNsAvOMgteGw+oIwgkdSmSOvmpcEpjiFuCLw='),
('OTHER','p05','illustrations/sleep-p05-dyn1.webp','sha256-/e2r8R+9wS8mCczSqbQE2ZJ4ALV2kUUdl8L5r3tK+Cw='),
('SLEEP','p05','illustrations/custom.png','custom');
""")
assert sql(migration) == "UPDATE 2"
assert sql(migration) == "UPDATE 0"
assert sql("SELECT count(*) FROM story_asset WHERE file LIKE '%rescue%'") == "2"
assert sql("SELECT file FROM story_asset WHERE story_id='OTHER'") == "illustrations/sleep-p05-dyn1.webp"
assert sql("SELECT count(*) FROM story_asset WHERE file='illustrations/custom.png'") == "1"
sql("UPDATE story_asset SET file='illustrations/sleep-p05-dyn1.webp', integrity='changed' WHERE story_id='SLEEP' AND slug='p05'")
assert sql(migration) == "UPDATE 0"
print("Passed: empty DB, two exact replacements, idempotence, other story, later file/hash edits preserved")
