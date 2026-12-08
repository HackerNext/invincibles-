import json
import os
import re
import socket
import subprocess
import time
import urllib.error
import urllib.request

API_KEY = os.environ["AI_API_KEY"].strip()
TASK = os.environ["ISSUE_BODY"]
API_URL = os.environ.get(
    "AI_API_URL",
    "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
)
FALLBACK_MODELS = ["gemini-3.6-flash", "gemini-3.5-flash-lite", "gemini-3.8-flash"]

INCLUDE_EXTS = (".kt", ".kts", ".xml", ".properties", ".toml")
SKIP_DIRS = {".git", ".gradle", "build", ".github"}
MAX_CONTEXT_CHARS = 28000


def collect_project_files():
    chunks = []
    used = 0
    for root, dirs, files in os.walk("."):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for fname in sorted(files):
            if fname.endswith(INCLUDE_EXTS):
                path = os.path.join(root, fname).lstrip("./")
                try:
                    with open(path, "r", encoding="utf-8", errors="ignore") as f:
                        content = f.read()
                except OSError:
                    continue
                entry = f"\n--- FILE: {path} ---\n{content}\n"
                if used + len(entry) > MAX_CONTEXT_CHARS:
                    continue
                chunks.append(entry)
                used += len(entry)
    return "".join(chunks) if chunks else "(No Android source files exist yet—generate the complete Android project from scratch.)"


def call_llm(system_prompt, user_prompt):
    last_err = None
    for model_name in FALLBACK_MODELS:
        for retry in range(2):
            payload = {
                "model": model_name,
                "temperature": 0.15,
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
            }
            req = urllib.request.Request(
                API_URL,
                data=json.dumps(payload).encode("utf-8"),
                headers={
                    "Authorization": f"Bearer {API_KEY}",
                    "Content-Type": "application/json",
                },
            )
            try:
                print(f"Calling {model_name} (try {retry + 1}/2)...")
                with urllib.request.urlopen(req, timeout=120) as res:
                    body = json.loads(res.read().decode("utf-8"))
                return body["choices"][0]["message"]["content"]
            except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, socket.timeout) as e:
                last_err = e
                code = getattr(e, "code", "timeout")
                print(f"{model_name} failed ({code}); retrying/switching model...")
                if code in (429, 500, 502, 503, 504, "timeout"):
                    time.sleep(5)
                    continue
                raise
    raise last_err


def apply_files(response):
    matches = re.findall(r"===FILE:\s*(.+?)\s*===\n(.*?)\n===END===", response, re.S)
    applied = []
    for raw_path, content in matches:
        path = raw_path.strip().lstrip("./")
        parent = os.path.dirname(path)
        if parent:
            os.makedirs(parent, exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(content.lstrip("\n"))
        applied.append(path)
    return applied


def run_build():
    build_cmd = ["./gradlew", "assembleDebug", "--stacktrace"] if os.path.exists("gradlew") else ["gradle", "assembleDebug", "--stacktrace"]
    res = subprocess.run(build_cmd, capture_output=True, text=True)
    combined = (res.stdout + "\n" + res.stderr).strip()
    return res.returncode == 0, combined[-4500:]


rules = open("AGENTS.md", encoding="utf-8").read() if os.path.exists("AGENTS.md") else ""
project_snapshot = collect_project_files()

system_prompt = (
    "You are an autonomous Android engineer. Follow AGENTS.md strictly. "
    "If no Android project files exist yet, generate ALL files required for a valid Android Gradle app: "
    "settings.gradle.kts, build.gradle.kts, gradle.properties, app/build.gradle.kts, "
    "app/src/main/AndroidManifest.xml, app/src/main/res/values/strings.xml, and MainActivity.kt. "
    "Ensure android.useAndroidX=true is in gradle.properties. "
    "Output ONLY complete file blocks using these exact markers:\n"
    "===FILE: relative/path/to/file===\n"
    "<complete file content>\n"
    "===END===\n"
    "Do not wrap file blocks in markdown code fences."
)

error_log = ""
for attempt in range(1, 5):
    print(f"=== Attempt {attempt}/4 ===")
    user_prompt = f"""AGENTS.md:
{rules}

Current Project Files:
{project_snapshot}

Requested App / Task:
{TASK}

Latest Compiler / Build Error (empty on first attempt):
{error_log}

Output every file needed so `gradle assembleDebug` succeeds and produces `app/build/outputs/apk/debug/app-debug.apk`.
"""
    reply = call_llm(system_prompt, user_prompt)
    changed = apply_files(reply)
    print("Updated files:", changed if changed else "NONE")

    ok, error_log = run_build()
    if ok:
        print(f"SUCCESS on attempt {attempt}")
        raise SystemExit(0)

    print("Build failed; feeding error log into next attempt...")
    project_snapshot = collect_project_files()

print("Failed after 4 attempts.")
raise SystemExit(1)
