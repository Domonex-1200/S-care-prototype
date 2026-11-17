"""Verify the deployed API using a Gmail plus alias and synthetic workout data.

The user enters only the S-care email verification code into a loopback web form.
No Google password or mail password is requested here. Private test credentials
stay under .build-tools; the public report contains no tokens or email addresses.
"""
import argparse
import copy
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import html
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from deploy import local_secret_inputs

ROOT = Path(__file__).resolve().parents[2]


def api(url, method, path, body=None, token=None, candidate=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if candidate:
        headers["X-Candidate-Id"] = candidate
    request = urllib.request.Request(url + path, method=method, headers=headers,
                                     data=None if body is None else json.dumps(body).encode())
    try:
        with urllib.request.urlopen(request, timeout=40) as response:
            status, data = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, data = error.code, error.read()
    if status != expected:
        raise RuntimeError(f"{method} {path}: expected {expected}, received {status}")
    return json.loads(data) if data else None


def private_file(path):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.touch(mode=0o600, exist_ok=True)
    if os.name == 'nt':
        import csv, io
        identity = subprocess.run(['whoami', '/user', '/fo', 'csv', '/nh'], capture_output=True, text=True, check=True)
        sid = next(csv.reader(io.StringIO(identity.stdout.strip())))[1]
        subprocess.run(['icacls', str(path), '/inheritance:r', '/grant:r', f'*{sid}:(F)', '*S-1-5-18:(F)'],
                       capture_output=True, check=True)
    else:
        path.chmod(0o600)


def verify_workout(state):
    url, token = state['url'], state['token']
    fixture = json.loads((ROOT / 'backend/src/test/resources/posefeedback/squat-2x12-request.json').read_text(encoding='utf-8'))
    path = '/api/v1/exercise-records'
    candidate = 'cloud-live-' + secrets.token_hex(12)
    api(url, 'GET', '/api/v1/users/me', expected=401)
    record = api(url, 'POST', path, fixture, token, candidate, expected=201)
    record_id = record['recordId']
    assert record['poseMeasurements'] == fixture['poseMeasurements']
    assert record['sessionDetails'] == fixture['sessionDetails']
    assert api(url, 'POST', path, fixture, token, candidate, expected=201)['recordId'] == record_id
    changed = copy.deepcopy(fixture)
    changed['poseMeasurements']['sets'][0]['repetitions'][0]['lowest']['KNEE'] += 1
    api(url, 'POST', path, changed, token, candidate, expected=409)
    consent_path = '/api/v1/users/me/ai-feedback-consent'
    evaluation_path = f'{path}/{record_id}/pose-evaluation'
    # Let the pre-consent task settle before making one explicit feedback request.
    deadline = time.monotonic() + 45
    while api(url, 'GET', evaluation_path, token=token)['evaluationStatus'] in ('QUEUED', 'RUNNING'):
        if time.monotonic() > deadline:
            raise RuntimeError('Pre-consent job did not settle.')
        time.sleep(2)
    consent = api(url, 'GET', consent_path, token=token)
    assert consent['available'], 'Cloud Tigris configuration is unavailable.'
    api(url, 'PUT', consent_path, {'enabled': True, 'policyVersion': consent['policyVersion']}, token)
    api(url, 'POST', evaluation_path, {}, token, expected=202)
    deadline = time.monotonic() + 660
    while True:
        evaluation = api(url, 'GET', evaluation_path, token=token)
        if evaluation['evaluationStatus'] not in ('QUEUED', 'RUNNING'):
            break
        if time.monotonic() > deadline:
            raise RuntimeError('Cloud AI feedback timed out.')
        time.sleep(3)
    assert evaluation['aiStatus'] == 'READY' and evaluation['feedback'], 'Cloud AI feedback did not reach READY.'
    assert evaluation['score'] is None
    state.update(record=record, evaluation=evaluation, candidate=candidate, fixture=fixture)
    private_path = ROOT / '.build-tools/cloud-verification/state.json'
    private_file(private_path)
    private_path.write_text(json.dumps(state), encoding='utf-8')
    report = {'status': 'PASSED', 'url': url, 'verifiedAt': datetime.now(timezone.utc).isoformat(),
              'realEmailCodeVerified': True, 'signupAndLogin': True, 'unauthenticatedAccessDenied': True,
              'cloudPostgresSaveAndRead': True, 'duplicateSaveDeduplicated': True, 'conflictingRetryRejected': True,
              'realTigrisCalled': True, 'model': evaluation['model'], 'aiStatus': evaluation['aiStatus'],
              'feedbackCount': len(evaluation['feedback']), 'recordId': record_id,
              'serverRevisionRestartVerified': False, 'deviceCameraVerified': False, 'syntheticDataOnly': True}
    (ROOT / 'tools/audit/gcp-live-verification.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
    print('Cloud SMTP/signup/records/idempotency/real Tigris verification PASSED. Private credentials were not printed.', flush=True)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def respond(self, body, status=200):
        running = self.server.phase == 'RUNNING'
        refresh = '<meta http-equiv="refresh" content="5;url=/">' if running else ''
        page = ('<!doctype html><meta charset="utf-8"><title>S-care 배포 검증</title>' + refresh +
                '<style>body{font:18px sans-serif;background:#15191c;color:#eef4f5;max-width:760px;margin:50px auto;padding:25px}'
                'p{line-height:1.7;color:#c7d3d5}input,button{font:inherit;padding:12px;border-radius:8px}'
                'button{background:#c8f45d;border:0;cursor:pointer}input[type=text]{width:220px}</style>' + body).encode()
        self.send_response(status)
        for key, value in {'Content-Type':'text/html; charset=utf-8', 'Content-Length':str(len(page)),
                           'Cache-Control':'no-store', 'Content-Security-Policy':"default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"}.items():
            self.send_header(key, value)
        self.end_headers()
        self.wfile.write(page)

    def do_GET(self):
        s = self.server
        hidden = f'<input type="hidden" name="csrf" value="{s.csrf}">'
        if s.phase == 'START':
            self.respond('<h1>S-care 배포 검증</h1><p>본인 Gmail의 테스트용 +별칭으로 S-care 인증 메일 1통을 보냅니다. '
                         '별도 테스트 계정을 사용하므로 일반 Gmail 주소의 앱 회원가입을 차지하지 않습니다.</p>'
                         '<p>인증 후에는 합성 스쿼트 24회 기록의 저장·중복 처리와 실제 티그리스 GPT 피드백을 검증합니다. '
                         '영상·실제 신체정보를 보내지 않습니다. 피드백 1건 요청에는 실패 시 재시도가 포함될 수 있습니다.</p>'
                         f'<form method="post" action="/send">{hidden}<p><label><input type="checkbox" name="consent" required> '
                         '테스트용 이메일 발송과 합성 측정값의 티그리스 전송에 동의합니다.</label></p>'
                         '<button>내 Gmail로 S-care 인증 메일 받기</button></form>')
        elif s.phase == 'CODE':
            self.respond('<h1>S-care 이메일 코드 입력</h1><p>Gmail에서 방금 받은 <b>S-care 회원가입 인증 코드 6자리</b>를 입력하세요. '
                         'Google 로그인 인증번호나 Gmail 앱 비밀번호가 아닙니다.</p>'
                         f'<form method="post" action="/verify">{hidden}<input type="text" name="code" inputmode="numeric" '
                         'pattern="[0-9]{6}" maxlength="6" required autocomplete="off"> <button>인증 후 배포 검증 실행</button></form>')
        elif s.phase == 'RUNNING':
            self.respond('<h1>Cloud 기능 검증 중</h1><p>저장·인증·실제 AI 피드백 응답을 확인하고 있습니다. 이 화면은 자동으로 갱신됩니다.</p>')
        elif s.phase == 'DONE':
            self.respond('<h1>배포 기능 검증이 통과했습니다.</h1><p>실제 메일 인증·회원가입·운동 기록 저장·중복 처리·티그리스 피드백을 확인했습니다.</p>')
        else:
            self.respond('<h1>검증을 완료하지 못했습니다.</h1><p>' + html.escape(s.failure) + '</p>', 400)

    def do_POST(self):
        s = self.server
        origin = f'http://127.0.0.1:{s.server_address[1]}'
        if self.headers.get('Origin') != origin or int(self.headers.get('Content-Length', '0')) > 4096:
            self.respond('<h1>요청을 거부했습니다.</h1>', 403)
            return
        fields = urllib.parse.parse_qs(self.rfile.read(int(self.headers.get('Content-Length', '0'))).decode())
        if not secrets.compare_digest(fields.get('csrf', [''])[0], s.csrf):
            self.respond('<h1>요청을 거부했습니다.</h1>', 403)
            return
        try:
            if self.path == '/send' and s.phase == 'START' and fields.get('consent'):
                api(s.state['url'], 'POST', '/api/v1/auth/email/send-code', {'email': s.state['address']}, expected=204)
                s.phase = 'CODE'
                print('Cloud S-care verification email sent to the owner Gmail plus alias. Awaiting code in local browser form.', flush=True)
            elif self.path == '/verify' and s.phase == 'CODE':
                code = fields.get('code', [''])[0]
                if not re.fullmatch(r'[0-9]{6}', code):
                    raise RuntimeError('Enter the six-digit S-care verification code.')
                state = s.state
                proof = api(state['url'], 'POST', '/api/v1/auth/email/verify-code',
                            {'email':state['address'], 'verificationCode':code})['verificationTicket']
                api(state['url'], 'POST', '/api/v1/auth/signup', {'email':state['address'], 'password':state['password'],
                                                                 'verificationTicket':proof}, expected=201)
                state['token'] = api(state['url'], 'POST', '/api/v1/auth/login',
                                      {'email':state['address'], 'password':state['password']})['accessToken']
                s.phase = 'RUNNING'
                def run():
                    try:
                        verify_workout(state)
                        s.phase = 'DONE'
                    except Exception as error:
                        s.failure = str(error) if isinstance(error, (RuntimeError, AssertionError)) else 'Cloud verification failed; inspect the cloud service logs.'
                        s.phase = 'FAILED'
                        print('Cloud verification did not complete. No credentials logged.', flush=True)
                threading.Thread(target=run, daemon=True).start()
            self.do_GET()
        except Exception as error:
            self.respond('<h1>요청을 완료하지 못했습니다.</h1><p>' + html.escape(str(error) if isinstance(error, RuntimeError) else 'Check the Cloud service status.') + '</p><a href="/">다시 입력</a>', 400)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', required=True)
    parser.add_argument('--check-persisted', action='store_true')
    args = parser.parse_args()
    parsed = urllib.parse.urlsplit(args.url)
    if parsed.scheme != 'https' or not parsed.netloc or parsed.username or parsed.query or parsed.fragment or parsed.path not in ('','/'):
        parser.error('Specify the deployed HTTPS origin only.')
    url = args.url.rstrip('/')
    if args.check_persisted:
        state = json.loads((ROOT / '.build-tools/cloud-verification/state.json').read_text())
        assert state['url'] == url
        token = api(url, 'POST', '/api/v1/auth/login', {'email':state['address'], 'password':state['password']})['accessToken']
        assert api(url, 'GET', f"/api/v1/exercise-records/{state['record']['recordId']}", token=token) == state['record']
        assert api(url, 'GET', f"/api/v1/exercise-records/{state['record']['recordId']}/pose-evaluation", token=token) == state['evaluation']
        # The original token must also remain valid across a revision change.
        api(url, 'GET', '/api/v1/users/me', token=state['token'])
        path = ROOT / 'tools/audit/gcp-live-verification.json'
        report = json.loads(path.read_text())
        report['serverRevisionRestartVerified'] = True
        path.write_text(json.dumps(report, indent=2), encoding='utf-8')
        print('Cloud revision restart: account, original JWT, workout and AI feedback persistence PASSED.')
        return
    sender = local_secret_inputs([ROOT / '.env.smtp'])['SMTP_USERNAME']
    local, domain = sender.rsplit('@', 1)
    address = local.split('+')[0] + '+scare-deploy-' + secrets.token_hex(3) + '@' + domain
    with ThreadingHTTPServer(('127.0.0.1', 0), Handler) as server:
        server.csrf, server.phase, server.failure = secrets.token_urlsafe(32), 'START', ''
        server.state = {'url':url, 'address':address, 'password':'Scare-Test-7!' + secrets.token_hex(16)}
        print(json.dumps({'verificationUrl':f'http://127.0.0.1:{server.server_address[1]}'}), flush=True)
        server.serve_forever()


if __name__ == '__main__':
    main()
