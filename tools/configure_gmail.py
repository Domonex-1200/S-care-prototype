"""One-time loopback-only Gmail credential setup. Never logs passwords or sends email."""
import csv
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
import os
from pathlib import Path
import re
import secrets
import smtplib
import ssl
import subprocess
import sys
import threading
from urllib.parse import parse_qs

ROOT = Path(__file__).resolve().parents[1]


def save_private(address, password):
    target = ROOT / ".env.smtp"
    if not target.exists():
        target.touch(mode=0o600)
    if os.name == "nt":
        identity = subprocess.run(["whoami", "/user", "/fo", "csv", "/nh"],
                                  capture_output=True, text=True, check=True)
        sid = next(csv.reader(io.StringIO(identity.stdout.strip())))[1]
        subprocess.run(["icacls", str(target), "/inheritance:r", "/grant:r", f"*{sid}:(F)", "*S-1-5-18:(F)"],
                       capture_output=True, check=True)
    else:
        target.chmod(0o600)
    target.write_text(f"SMTP_HOST=smtp.gmail.com\nSMTP_PORT=587\nSMTP_FROM={address}\n"
                      f"SMTP_USERNAME={address}\nSMTP_PASSWORD={password}\nSMTP_STARTTLS=true\nSMTP_SSL=false\n",
                      encoding="utf-8")


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send_page(self, body, status=200):
        content = ("<!doctype html><html lang='ko'><meta charset='utf-8'><title>S-care Gmail 설정</title>"
                   "<style>body{background:#121617;color:#eee;font:18px system-ui;max-width:620px;margin:70px auto;padding:24px}"
                   "input{display:block;box-sizing:border-box;width:100%;padding:13px;margin:9px 0 24px;font:inherit;background:#252c2f;"
                   "color:white;border:1px solid #637174;border-radius:8px}button{padding:14px 24px;font:inherit;background:#c8f45d;"
                   "border:0;border-radius:8px;cursor:pointer}p{line-height:1.7;color:#c2ccce}h1{font-size:28px}</style>" + body + "</html>").encode()
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(content)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
        self.send_header("Referrer-Policy", "no-referrer")
        self.end_headers()
        self.wfile.write(content)

    def do_GET(self):
        if self.path != "/":
            self.send_page("<h1>페이지를 찾을 수 없습니다.</h1>", 404)
            return
        self.send_page("<h1>S-care Gmail 설정</h1><p>Gmail 주소와 발급 결과 창에 나온 <b>실제 16자리 앱 비밀번호</b>를 입력하세요. "
                       "Google 계정의 일반 비밀번호나 앱 이름을 입력하는 칸이 아닙니다.</p>"
                       "<p>이 화면은 이 PC에서만 열립니다. 저장 시 Gmail SMTP로 인증을 확인하며, 메일은 보내지 않습니다. "
                       "비밀번호는 채팅·로그에 표시하지 않고 이 PC의 비공개 설정 파일에 저장합니다.</p>"
                       "<form method='post' action='/save'><label>Gmail 주소<input type='email' name='email' autocomplete='username' required></label>"
                       "<label>앱 비밀번호<input type='password' name='password' autocomplete='off' required></label>"
                       f"<input type='hidden' name='csrf' value='{self.server.csrf}'>"
                       "<button type='submit'>Gmail 인증 확인 후 저장</button></form>")

    def do_POST(self):
        expected = f"http://127.0.0.1:{self.server.server_port}"
        if self.path != "/save" or self.headers.get("Origin") != expected or self.headers.get("Host") != expected.removeprefix("http://"):
            self.send_page("<h1>허용되지 않은 요청입니다.</h1>", 403)
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > 4096:
                raise ValueError()
            fields = parse_qs(self.rfile.read(length).decode("utf-8"), strict_parsing=True)
            if not secrets.compare_digest(fields.get("csrf", [""])[0], self.server.csrf):
                raise ValueError()
            address = fields.get("email", [""])[0].strip()
            password = "".join(fields.get("password", [""])[0].split())
            if len(address) > 254 or not re.fullmatch(r"[^\s<>@]+@[^\s<>@]+\.[^\s<>@]+", address) or not re.fullmatch(r"[A-Za-z0-9]{16}", password):
                raise ValueError()
        except (ValueError, UnicodeError):
            self.send_page("<h1>입력값을 확인해 주세요.</h1><p>Gmail 주소와 실제 16자리 앱 비밀번호가 필요합니다.</p><a href='/'>다시 입력</a>", 400)
            return
        try:
            with smtplib.SMTP("smtp.gmail.com", 587, timeout=20) as smtp:
                smtp.ehlo()
                smtp.starttls(context=ssl.create_default_context())
                smtp.ehlo()
                smtp.login(address, password)
            save_private(address, password)
        except Exception:
            self.send_page("<h1>인증 또는 저장을 완료하지 못했습니다.</h1><p>Gmail 주소·앱 비밀번호·네트워크 연결을 확인해 주세요. "
                           "계정의 일반 비밀번호는 사용할 수 없습니다.</p><a href='/'>다시 입력</a>", 400)
            return
        self.server.saved = True
        self.send_page("<h1>Gmail 설정을 저장했습니다.</h1><p>Gmail SMTP 인증이 통과했습니다. 비밀번호를 채팅에 보내지 않아도 됩니다. "
                       "이 창을 닫고 배포 작업을 계속하면 됩니다.</p>")
        print("SMTP login PASSED. Private local configuration saved. No email sent.", flush=True)
        threading.Thread(target=self.server.shutdown, daemon=True).start()


if __name__ == "__main__":
    # Some MinGW Python installations have an empty CA store. Use native Windows
    # Python's system trust store rather than weakening TLS certificate validation.
    native = ROOT / '.build-tools/google-cloud/google-cloud-sdk/platform/bundledpython/python.exe'
    if os.name == 'nt' and ssl.create_default_context().cert_store_stats()['x509_ca'] == 0:
        if native.exists() and Path(sys.executable).resolve() != native.resolve():
            os.execv(str(native), [str(native), str(Path(__file__).resolve())])
        raise RuntimeError('No trusted CA roots found. Run using native Windows Python; TLS verification must stay enabled.')
    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        server.csrf = secrets.token_urlsafe(32)
        server.saved = False
        print(json.dumps({"setupUrl": f"http://127.0.0.1:{server.server_port}"}), flush=True)
        server.serve_forever()
