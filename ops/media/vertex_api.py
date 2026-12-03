"""Vertex Standard PayGo adapter for offline audio preparation (service account/ADC)."""
import base64
import json
import random
import re
import threading
import time

import google.auth
from google.auth.transport.requests import Request
from google.oauth2 import service_account
import requests


class VertexApi:
    def __init__(self, project, credentials_path=None, service_account_json=None, location="global"):
        if not project or not re.fullmatch(r"[a-z][a-z0-9-]{4,61}[a-z0-9]|[0-9]+", project):
            raise ValueError("A valid Vertex project ID is required")
        if location not in ("global", "us", "eu"):
            raise ValueError("Vertex TTS location must be global, us or eu")
        scopes = ["https://www.googleapis.com/auth/cloud-platform"]
        if credentials_path:
            self.credentials = service_account.Credentials.from_service_account_file(credentials_path, scopes=scopes)
        elif service_account_json:
            raw = service_account_json.strip()
            if not raw.startswith("{"):
                raw = base64.b64decode(raw).decode()
            self.credentials = service_account.Credentials.from_service_account_info(json.loads(raw), scopes=scopes)
        else:
            self.credentials, _ = google.auth.default(scopes=scopes)
        self.lock = threading.Lock()
        host = "aiplatform.googleapis.com" if location == "global" else f"aiplatform.{location}.rep.googleapis.com"
        self.base = f"https://{host}/v1/projects/{project}/locations/{location}/publishers/google/models/"

    def generate(self, model, body):
        if not re.fullmatch(r"[a-zA-Z0-9._-]+", model):
            raise ValueError("Invalid model ID")
        for attempt in range(4):
            with self.lock:
                if not self.credentials.valid:
                    try:
                        self.credentials.refresh(Request())
                    except Exception:
                        raise RuntimeError("Vertex authentication failed") from None
                token = self.credentials.token
            response = requests.post(self.base + model + ":generateContent", json=body,
                                     headers={"Authorization": "Bearer " + token,
                                              "X-Vertex-AI-LLM-Request-Type": "shared"}, timeout=120)
            if response.status_code == 200:
                return response.json()
            if response.status_code not in (429, 500, 502, 503, 504) or attempt == 3:
                raise RuntimeError(f"Vertex HTTP {response.status_code}")
            delay = min(30, 2 ** attempt + random.random())
            retry_after = response.headers.get("Retry-After", "")
            if retry_after.isdigit():
                delay = max(delay, min(60, int(retry_after)))
            time.sleep(delay)


def text_output(response):
    return "".join(part.get("text", "") for part in response.get("candidates", [{}])[0]
                   .get("content", {}).get("parts", []) if not part.get("thought")).strip()
