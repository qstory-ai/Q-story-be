"""Verify or upload these two immutable QA-07 objects; never changes DB references."""
import argparse
import hashlib
import json
from pathlib import Path
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parent
PROJECT = "https://kbghxgejrkebdhjwizbr.supabase.co"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--upload", action="store_true")
    parser.add_argument("--env-file", type=Path)
    args = parser.parse_args()
    env = {}
    if args.upload:
        if args.env_file is None:
            parser.error("--upload requires --env-file")
        for line in args.env_file.read_text(encoding="utf-8-sig").splitlines():
            key, separator, value = line.partition("=")
            if separator and key.strip() in {"SUPABASE_URL", "SUPABASE_SERVICE_ROLE_KEY"}:
                env[key.strip()] = value.strip().strip("\"").strip("'")
        if env.get("SUPABASE_URL", "").rstrip("/") != PROJECT or not env.get("SUPABASE_SERVICE_ROLE_KEY"):
            raise SystemExit("Project configuration does not match the source assets")
    manifest = json.loads((ROOT / "manifest.json").read_text(encoding="utf-8"))
    for asset in manifest["assets"]:
        data = (ROOT / asset["file"]).read_bytes()
        if hashlib.sha256(data).hexdigest() != asset["sha256"]:
            raise SystemExit("Local asset hash mismatch: " + asset["file"])
        object_path = manifest["bucket"] + "/" + asset["object"]
        public_url = PROJECT + "/storage/v1/object/public/" + object_path
        try:
            with urllib.request.urlopen(public_url, timeout=30) as response:
                published = response.read()
        except urllib.error.HTTPError as error:
            if error.code not in {400, 404} or not args.upload:
                raise SystemExit("Public verification failed, HTTP " + str(error.code)) from None
            request = urllib.request.Request(PROJECT + "/storage/v1/object/" + object_path, data=data, method="POST",
                headers={"Authorization": "Bearer " + env["SUPABASE_SERVICE_ROLE_KEY"], "apikey": env["SUPABASE_SERVICE_ROLE_KEY"],
                         "Content-Type": "image/png", "x-upsert": "false", "cache-control": "public, max-age=31536000"})
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    response.read()
            except urllib.error.HTTPError as upload_error:
                raise SystemExit("Upload failed, HTTP " + str(upload_error.code)) from None
            with urllib.request.urlopen(public_url, timeout=30) as response:
                published = response.read()
        if hashlib.sha256(published).hexdigest() != asset["sha256"]:
            raise SystemExit("Existing public asset differs; refusing to overwrite: " + asset["file"])
        print(asset["file"] + ": local/public SHA-256 matched")


if __name__ == "__main__":
    main()
