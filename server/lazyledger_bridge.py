#!/usr/bin/env python3
"""
LazyLedger Self-Hosted Cloud Bridge.
- Authenticated AI text & screenshot (multimodal) endpoints backed by local subscription CLIs (`agy`, `codex`).
- Live cached JPY -> CNY FX rate endpoint (so phones work reliably even without VPN).
- Private mobile-friendly APK download page & latest APK stream.
Zero external Python dependencies (stdlib only).
"""

import base64
import hashlib
import hmac
import json
import os
import secrets
import shutil
import subprocess
import tempfile
import threading
import time
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse

BASE_DIR = Path(__file__).resolve().parent
CONFIG_PATH = BASE_DIR / "config.json"
RELEASES_DIR = BASE_DIR / "releases"
TMP_IMG_DIR = BASE_DIR / "tmp_img"
LATEST_APK_PATH = RELEASES_DIR / "LazyLedger-latest.apk"
METADATA_PATH = RELEASES_DIR / "metadata.json"

CLI_SEMAPHORE = threading.Semaphore(2)
FX_CACHE_LOCK = threading.Lock()
FX_CACHE: dict = {"rate": None, "source": None, "updated_at": None, "fetched_at": 0.0}


def load_or_init_config() -> dict:
    RELEASES_DIR.mkdir(parents=True, exist_ok=True)
    TMP_IMG_DIR.mkdir(parents=True, exist_ok=True)
    if CONFIG_PATH.exists():
        with CONFIG_PATH.open("r", encoding="utf-8") as f:
            return json.load(f)

    cfg = {
        "host": "0.0.0.0",
        "port": 8787,
        "auth_token": "ll_" + secrets.token_urlsafe(24),
        "download_token": "dl_" + secrets.token_urlsafe(18),
        "timeout_seconds": 95,
    }
    with CONFIG_PATH.open("w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2, ensure_ascii=False)
    os.chmod(CONFIG_PATH, 0o600)
    return cfg


CONFIG = load_or_init_config()


def _cli_env() -> dict:
    env = os.environ.copy()
    home = str(Path.home())
    extra_paths = [
        f"{home}/.local/bin",
        "/usr/local/bin",
        "/usr/bin",
        "/bin",
    ]
    env["PATH"] = ":".join(extra_paths + [env.get("PATH", "")])
    env.setdefault("HOME", home)
    # Match headless SSH credential backend used when `agy login` was run over SSH
    env.setdefault("SSH_CONNECTION", "127.0.0.1 1 127.0.0.1 22")
    return env


def available_backends() -> list[str]:
    env_path = _cli_env()["PATH"]
    found = []
    if shutil.which("agy", path=env_path):
        found.append("agy")
    if shutil.which("codex", path=env_path):
        found.append("codex")
    return found


def fetch_jpy_to_cny_rate(force_refresh: bool = False) -> dict:
    now = time.time()
    with FX_CACHE_LOCK:
        if not force_refresh and FX_CACHE["rate"] and (now - FX_CACHE["fetched_at"] < 3600):
            return {
                "ok": True,
                "jpy_to_cny": FX_CACHE["rate"],
                "source": FX_CACHE["source"],
                "updated_at": FX_CACHE["updated_at"],
            }

    sources = [
        ("open.er-api.com", "https://open.er-api.com/v6/latest/JPY"),
        ("frankfurter.dev", "https://api.frankfurter.dev/v1/latest?from=JPY&to=CNY"),
    ]
    last_err = "unknown"
    for name, url in sources:
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "LazyLedgerBridge/1.1"})
            with urllib.request.urlopen(req, timeout=8) as resp:
                data = json.loads(resp.read().decode("utf-8"))
            rate = float(data["rates"]["CNY"])
            if 0.01 <= rate <= 0.25:
                updated = data.get("time_last_update_utc") or data.get("date") or time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime())
                with FX_CACHE_LOCK:
                    FX_CACHE["rate"] = rate
                    FX_CACHE["source"] = name
                    FX_CACHE["updated_at"] = updated
                    FX_CACHE["fetched_at"] = now
                return {
                    "ok": True,
                    "jpy_to_cny": rate,
                    "source": name,
                    "updated_at": updated,
                }
        except Exception as e:
            last_err = f"{name}: {e}"

    with FX_CACHE_LOCK:
        if FX_CACHE["rate"]:
            return {
                "ok": True,
                "jpy_to_cny": FX_CACHE["rate"],
                "source": FX_CACHE["source"],
                "updated_at": FX_CACHE["updated_at"],
            }
    raise RuntimeError(f"FX fetch failed: {last_err}")


def invoke_cli(
    backend: str,
    system_prompt: str,
    user_prompt: str,
    model: str | None = None,
    image_path: Path | None = None,
) -> tuple[str, int]:
    backend = (backend or "agy").strip().lower()
    if backend not in ("agy", "codex"):
        raise ValueError(f"Unsupported backend: {backend}")

    env = _cli_env()
    combined_prompt = (
        f"[System Instructions]\n{system_prompt.strip()}\n\n"
        f"[User Request]\n{user_prompt.strip()}"
        if system_prompt.strip()
        else user_prompt.strip()
    )
    timeout_s = int(CONFIG.get("timeout_seconds", 95))

    with CLI_SEMAPHORE:
        t0 = time.monotonic()
        if backend == "agy":
            agy_bin = shutil.which("agy", path=env["PATH"])
            if not agy_bin:
                raise RuntimeError("agy CLI not found on server")
            cmd = [
                agy_bin,
                "-p",
                combined_prompt,
                "--effort",
                "low",
                "--output-format",
                "text",
                "--disable-slash-commands",
            ]
            if image_path is not None:
                cmd.append("--dangerously-skip-permissions")
            if model and model.strip():
                cmd.extend(["--model", model.strip()])
            proc = subprocess.run(
                cmd,
                stdin=subprocess.DEVNULL,
                capture_output=True,
                text=True,
                timeout=timeout_s,
                env=env,
                cwd=str(BASE_DIR),
            )
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            if proc.returncode != 0:
                err = (proc.stderr or proc.stdout or f"exit {proc.returncode}").strip()
                raise RuntimeError(f"agy failed: {err[:400]}")
            reply = proc.stdout.strip()
            if not reply:
                raise RuntimeError("agy returned empty output")
            return reply, elapsed_ms

        # codex exec
        codex_bin = shutil.which("codex", path=env["PATH"])
        if not codex_bin:
            raise RuntimeError("codex CLI not found on server")
        with tempfile.NamedTemporaryFile(prefix="codex_out_", suffix=".txt", delete=False) as tmp:
            out_path = Path(tmp.name)
        try:
            cmd = [
                codex_bin,
                "exec",
                "--skip-git-repo-check",
                "-o",
                str(out_path),
            ]
            if image_path is not None:
                cmd.extend(["-i", str(image_path)])
            if model and model.strip():
                cmd.extend(["-m", model.strip()])
            cmd.append(combined_prompt)

            proc = subprocess.run(
                cmd,
                stdin=subprocess.DEVNULL,
                capture_output=True,
                text=True,
                timeout=timeout_s,
                env=env,
                cwd=str(BASE_DIR),
            )
            elapsed_ms = int((time.monotonic() - t0) * 1000)
            file_reply = out_path.read_text(encoding="utf-8", errors="replace").strip() if out_path.exists() else ""
            if proc.returncode != 0 and not file_reply:
                err = (proc.stderr or proc.stdout or f"exit {proc.returncode}").strip()
                raise RuntimeError(f"codex failed: {err[:400]}")
            reply = file_reply or proc.stdout.strip()
            if not reply:
                raise RuntimeError("codex returned empty output")
            return reply, elapsed_ms
        finally:
            out_path.unlink(missing_ok=True)


def apk_metadata() -> dict:
    if METADATA_PATH.exists():
        try:
            return json.loads(METADATA_PATH.read_text(encoding="utf-8"))
        except Exception:
            pass
    if not LATEST_APK_PATH.exists():
        return {}
    stat = LATEST_APK_PATH.stat()
    sha = hashlib.sha256(LATEST_APK_PATH.read_bytes()).hexdigest()
    return {
        "version": "latest",
        "filename": LATEST_APK_PATH.name,
        "size_bytes": stat.st_size,
        "sha256": sha,
        "updated_at": time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime(stat.st_mtime)),
    }


def render_download_page(dl_token: str) -> bytes:
    meta = apk_metadata()
    exists = LATEST_APK_PATH.exists()
    size_mb = f"{meta.get('size_bytes', 0) / (1024 * 1024):.2f} MB" if exists else "尚未上传"
    version = meta.get("version", "未上传")
    updated_at = meta.get("updated_at", "-")
    sha_short = (meta.get("sha256", "") or "")[:16]
    apk_url = f"/dl/{dl_token}/LazyLedger-latest.apk"

    button_html = (
        f'<a class="btn" href="{apk_url}">下载懒账本 APK ({version})</a>'
        if exists
        else '<div class="muted">暂无可用 APK，请稍后再试。</div>'
    )

    html = f"""<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>懒账本 · やさしい家計簿 APK 下载</title>
  <style>
    body {{ margin:0; background:#F8F4EE; color:#2D2A26; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",sans-serif; padding:24px 16px; }}
    .card {{ max-width:440px; margin:0 auto; background:#fff; border:1px solid #E8E0D4; border-radius:24px; padding:24px; box-shadow:0 6px 24px rgba(45,42,38,.06); }}
    .tag {{ display:inline-block; background:#E9F1EC; color:#4F7762; padding:4px 12px; border-radius:999px; font-size:12px; font-weight:600; }}
    h1 {{ margin:12px 0 6px; font-size:24px; }}
    .muted {{ color:#847B70; font-size:14px; line-height:1.6; }}
    .meta {{ background:#F2ECE2; border-radius:16px; padding:14px; margin:18px 0; font-size:13px; line-height:1.8; font-variant-numeric:tabular-nums; }}
    .btn {{ display:block; text-align:center; background:#4F7762; color:#fff; text-decoration:none; padding:14px 18px; border-radius:999px; font-weight:600; font-size:16px; }}
    .tip {{ margin-top:18px; background:#F9ECE6; border-radius:16px; padding:14px; font-size:13px; color:#5A4940; line-height:1.6; }}
  </style>
</head>
<body>
  <div class="card">
    <span class="tag">やさしい家計簿 · 私有分发</span>
    <h1>懒账本 Android 版</h1>
    <div class="muted">手机浏览器直接下载安装，免电脑传包。</div>
    <div class="meta">
      <div>版本：<strong>{version}</strong></div>
      <div>大小：{size_mb}</div>
      <div>更新：{updated_at}</div>
      <div>SHA-256：{sha_short}…</div>
    </div>
    {button_html}
    <div class="tip">
      <strong>Android 13+ 安装后开启自动抓单：</strong><br/>
      若「通知使用权」开关呈灰色，进入系统「应用详情」→ 右上角「⋮」→「允许受限设置」，即可开启通知监听。
    </div>
  </div>
</body>
</html>"""
    return html.encode("utf-8")


class BridgeHandler(BaseHTTPRequestHandler):
    server_version = "LazyLedgerBridge/1.1"

    def log_message(self, fmt: str, *args) -> None:
        ts = time.strftime("%Y-%m-%d %H:%M:%S")
        print(f"[{ts}] {self.address_string()} {fmt % args}", flush=True)

    def _send_json(self, code: int, payload: dict) -> None:
        raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _check_bearer(self) -> bool:
        expected = CONFIG["auth_token"]
        header = self.headers.get("Authorization", "")
        if not header.startswith("Bearer "):
            return False
        provided = header[7:].strip()
        return hmac.compare_digest(provided, expected)

    def _read_json_body(self, max_bytes: int = 256_000) -> dict:
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0 or length > max_bytes:
            raise ValueError(f"Invalid request body size: {length}")
        data = self.rfile.read(length)
        return json.loads(data.decode("utf-8"))

    def do_HEAD(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        dl_token = CONFIG["download_token"]
        if path == f"/dl/{dl_token}/LazyLedger-latest.apk" and LATEST_APK_PATH.exists():
            size = LATEST_APK_PATH.stat().st_size
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Disposition", 'attachment; filename="LazyLedger-latest.apk"')
            self.send_header("Content-Length", str(size))
            self.end_headers()
            return
        if path in ("/health", "/fx-rate", f"/dl/{dl_token}"):
            self.send_response(200)
            self.end_headers()
            return
        self.send_response(404)
        self.end_headers()

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/") or "/"
        dl_token = CONFIG["download_token"]

        if path == "/health":
            self._send_json(200, {
                "ok": True,
                "service": "lazyledger-bridge",
                "version": "1.1",
                "backends": available_backends(),
            })
            return

        if path in ("/fx-rate", "/api/v1/fx-rate"):
            try:
                force = "refresh=1" in (parsed.query or "")
                self._send_json(200, fetch_jpy_to_cny_rate(force_refresh=force))
            except Exception as e:
                self._send_json(502, {"ok": False, "error": str(e)})
            return

        if path == "/api/v1/health":
            if not self._check_bearer():
                self._send_json(401, {"ok": False, "error": "Unauthorized"})
                return
            self._send_json(200, {
                "ok": True,
                "service": "lazyledger-bridge",
                "version": "1.1",
                "backends": available_backends(),
                "apk_version": apk_metadata().get("version"),
            })
            return

        if path == f"/dl/{dl_token}":
            page = render_download_page(dl_token)
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(page)))
            self.end_headers()
            self.wfile.write(page)
            return

        if path == f"/dl/{dl_token}/LazyLedger-latest.apk":
            if not LATEST_APK_PATH.exists():
                self._send_json(404, {"ok": False, "error": "APK not uploaded yet"})
                return
            size = LATEST_APK_PATH.stat().st_size
            self.send_response(200)
            self.send_header("Content-Type", "application/vnd.android.package-archive")
            self.send_header("Content-Disposition", 'attachment; filename="LazyLedger-latest.apk"')
            self.send_header("Content-Length", str(size))
            self.end_headers()
            with LATEST_APK_PATH.open("rb") as f:
                shutil.copyfileobj(f, self.wfile, length=64 * 1024)
            return

        self._send_json(404, {"ok": False, "error": "Not Found"})

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path.rstrip("/")

        if path not in ("/api/v1/chat", "/api/v1/analyze", "/api/v1/parse-fallback", "/api/v1/parse-screenshot"):
            self._send_json(404, {"ok": False, "error": "Not Found"})
            return

        if not self._check_bearer():
            self._send_json(401, {"ok": False, "error": "Unauthorized"})
            return

        if path == "/api/v1/parse-screenshot":
            self._handle_parse_screenshot()
            return

        try:
            body = self._read_json_body(max_bytes=256_000)
            backend = str(body.get("backend", "agy"))
            system_prompt = str(body.get("system_prompt", ""))
            user_prompt = str(body.get("prompt", ""))
            model = body.get("model")
            if not user_prompt.strip():
                self._send_json(400, {"ok": False, "error": "prompt is required"})
                return
            reply, elapsed_ms = invoke_cli(backend, system_prompt, user_prompt, model)
            self._send_json(200, {
                "ok": True,
                "backend": backend,
                "reply": reply,
                "elapsed_ms": elapsed_ms,
            })
        except subprocess.TimeoutExpired:
            self._send_json(504, {"ok": False, "error": "CLI invocation timed out"})
        except ValueError as e:
            self._send_json(400, {"ok": False, "error": str(e)})
        except Exception as e:
            self._send_json(500, {"ok": False, "error": str(e)})

    def _handle_parse_screenshot(self) -> None:
        img_path: Path | None = None
        try:
            body = self._read_json_body(max_bytes=6_000_000)
            backend = str(body.get("backend", "agy"))
            image_b64 = str(body.get("image_base64", "")).strip()
            mime_type = str(body.get("mime_type", "image/jpeg")).lower()
            default_currency = str(body.get("default_currency", "JPY")).upper()
            model = body.get("model")

            if not image_b64:
                self._send_json(400, {"ok": False, "error": "image_base64 is required"})
                return

            img_bytes = base64.b64decode(image_b64)
            if len(img_bytes) < 64:
                self._send_json(400, {"ok": False, "error": "image data too small"})
                return

            ext = ".png" if "png" in mime_type else ".jpg"
            TMP_IMG_DIR.mkdir(parents=True, exist_ok=True)
            img_path = TMP_IMG_DIR / f"shot_{secrets.token_hex(8)}{ext}"
            img_path.write_bytes(img_bytes)

            system_prompt = (
                "你是「懒账本」付款与账单截图识别引擎。"
                "只返回一行合法 JSON，禁止 Markdown 代码块或任何多余解释。"
            )
            user_prompt = (
                f"请先使用图片/文件读取工具查看本地图片文件 `{img_path}`，识别其中的所有资金流水记录"
                "（包含付款消费、发红包/转出，以及收款/AA回款/收红包/退款；多行账单列表就全部提取；忽略账户余额）。\n"
                "严格按以下 JSON 格式返回：\n"
                '{"items":[{"type":"EXPENSE","amount":680,"currency":"JPY","merchant":"セブン-イレブン","category":"DINING_CONVENIENCE","channel":"PAYPAY","note":"简短备注"}]}\n'
                f"规则：type 只能是 EXPENSE（支出/发红包/转出）或 INCOME（收款/AA回款/收红包/退款）；"
                f"currency 只能是 JPY 或 CNY（未明确标注时默认 {default_currency}）；"
                "category 只能是 DINING_CONVENIENCE / DRINKS_SNACKS / TRANSIT / DAILY_SHOPPING / ENTERTAINMENT / TRANSFER_REDPACKET / INCOME_REFUND / OTHER；"
                "channel 只能是 PAYPAY / WECHAT_PAY / ALIPAY / CREDIT_CARD / SUICA_PASMO / CASH_MANUAL；"
                "若图中没有任何资金流水记录，返回 {\"items\":[]}。"
            )

            reply, elapsed_ms = invoke_cli(
                backend=backend,
                system_prompt=system_prompt,
                user_prompt=user_prompt,
                model=model,
                image_path=img_path,
            )
            self._send_json(200, {
                "ok": True,
                "backend": backend,
                "reply": reply,
                "elapsed_ms": elapsed_ms,
            })
        except subprocess.TimeoutExpired:
            self._send_json(504, {"ok": False, "error": "Screenshot CLI invocation timed out"})
        except ValueError as e:
            self._send_json(400, {"ok": False, "error": str(e)})
        except Exception as e:
            self._send_json(500, {"ok": False, "error": str(e)})
        finally:
            if img_path is not None:
                img_path.unlink(missing_ok=True)


def main() -> None:
    host = CONFIG.get("host", "0.0.0.0")
    port = int(CONFIG.get("port", 8787))
    httpd = ThreadingHTTPServer((host, port), BridgeHandler)
    print(f"LazyLedger Bridge v1.1 listening on http://{host}:{port}", flush=True)
    print(f"Available CLI backends: {available_backends()}", flush=True)
    httpd.serve_forever()


if __name__ == "__main__":
    main()
