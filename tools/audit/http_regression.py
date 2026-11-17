"""Regression checks for audit fixes using isolated local PostgreSQL and captured SMTP.
python tools/audit/http_regression.py --pg-bin PATH_TO_POSTGRES_BIN
"""
import argparse
import base64
import copy
import hmac
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socketserver
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from backend.scripts.verify_integrated import CaptureSmtp, unused_port, HIDDEN


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--pg-bin', type=Path, required=True)
    args = parser.parse_args()
    pg_bin = args.pg_bin.resolve()
    def pg(name):
        return str(pg_bin / (name + ('.exe' if os.name == 'nt' else '')))
    work = ROOT / '.build-tools/audit-http' / uuid.uuid4().hex
    work.mkdir(parents=True)
    pg_port, port = unused_port(), unused_port()
    data = work / 'pgdata'
    smtp = socketserver.ThreadingTCPServer(('127.0.0.1', 0), CaptureSmtp)
    smtp.messages, smtp.daemon_threads = [], True
    threading.Thread(target=smtp.serve_forever, daemon=True).start()
    key = secrets.token_bytes(32)
    env = dict(os.environ, SPRING_PROFILES_ACTIVE='postgresql,smtp',
        DB_URL=f'jdbc:postgresql://127.0.0.1:{pg_port}/scare_db', DB_USERNAME='scare_user', DB_PASSWORD='',
        JWT_SECRET=base64.b64encode(key).decode(), SMTP_HOST='127.0.0.1', SMTP_PORT=str(smtp.server_address[1]),
        SMTP_USERNAME='', SMTP_PASSWORD='', SMTP_FROM='audit@scare.test', SERVER_PORT=str(port))
    processes, handles, findings, normal = [], [], [], []
    base = f'http://127.0.0.1:{port}'

    def launch(command, name):
        log = (work / name).open('ab'); handles.append(log)
        process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT, env=env, creationflags=HIDDEN)
        processes.append(process)
        return process

    def http(method, path, body=None, token=None, extra=None):
        headers = {'Content-Type': 'application/json'}
        if token: headers['Authorization'] = 'Bearer ' + token
        headers.update(extra or {})
        request = urllib.request.Request(base + path, method=method, headers=headers,
            data=None if body is None else json.dumps(body).encode())
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                code, raw = response.status, response.read()
        except urllib.error.HTTPError as error:
            code, raw = error.code, error.read()
        return code, json.loads(raw) if raw else None

    def expect(status, method, path, body=None, token=None, extra=None):
        code, value = http(method, path, body, token, extra)
        assert code == status, f'{method} {path}: expected {status}, got {code}, code={value.get("code") if isinstance(value, dict) else ""}'
        return value

    def wait(check, process):
        end = time.monotonic() + 90
        while time.monotonic() < end:
            assert process.poll() is None, f'Process exited; see {work}'
            try:
                if check(): return
            except (OSError, urllib.error.URLError): pass
            time.sleep(.25)
        raise AssertionError(f'Timeout; see {work}')

    def get_code(address):
        expect(204, 'POST', '/api/v1/auth/email/send-code', {'email': address})
        message = next(message for message in reversed(smtp.messages) if message['To'] == address)
        return re.search(r'\b\d{6}\b', message.get_body(preferencelist=('plain',)).get_content()).group()

    def register():
        email = uuid.uuid4().hex + '@example.test'
        password = 'Audit-password-' + secrets.token_hex(8)
        code = get_code(email)
        proof = expect(200, 'POST', '/api/v1/auth/email/verify-code', {'email': email, 'verificationCode': code})['verificationTicket']
        expect(201, 'POST', '/api/v1/auth/signup', {'email': email, 'password': password, 'verificationTicket': proof})
        return expect(200, 'POST', '/api/v1/auth/login', {'email': email, 'password': password})

    database = server = None
    try:
        print('Creating isolated PostgreSQL and SMTP audit environment', flush=True)
        with (work / 'initdb.log').open('wb') as output:
            subprocess.run([pg('initdb'), '-D', str(data), '-U', 'scare_user', '-A', 'trust', '--encoding=UTF8', '--locale=C'],
                check=True, timeout=180, stdout=output, stderr=subprocess.STDOUT, creationflags=HIDDEN)
        database = launch([pg('postgres'), '-D', str(data), '-p', str(pg_port), '-h', '127.0.0.1'], 'postgres.log')
        wait(lambda: subprocess.run([pg('pg_isready'), '-h', '127.0.0.1', '-p', str(pg_port), '-U', 'scare_user'],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN).returncode == 0, database)
        subprocess.run([pg('createdb'), '-h', '127.0.0.1', '-p', str(pg_port), '-U', 'scare_user', 'scare_db'], check=True, creationflags=HIDDEN)
        server = launch([shutil.which('java'), '-jar', str(ROOT / 'backend/build/libs/backend-0.0.1-SNAPSHOT.jar'),
            '--spring.mail.properties.mail.smtp.auth=false', '--spring.mail.properties.mail.smtp.starttls.enable=false',
            '--spring.mail.properties.mail.smtp.starttls.required=false', '--logging.level.root=WARN'], 'backend.log')
        wait(lambda: http('GET', '/v3/api-docs')[0] == 200, server)
        normal.append('Empty PostgreSQL migrations V1/V2/V3 and application startup passed')
        address, password = uuid.uuid4().hex + '@example.test', 'Different-client-password!1'
        otp = get_code(address)
        wrong = '000000' if otp != '000000' else '111111'
        for attempt in range(5):
            expect(400 if attempt < 4 else 429, 'POST', '/api/v1/auth/email/verify-code', {'email': address, 'verificationCode': wrong})
        assert expect(429, 'POST', '/api/v1/auth/email/verify-code', {'email': address, 'verificationCode': otp})['code'] == 'EMAIL_VERIFICATION_LOCKED'
        findings.append({'id': 'OTP_ATTEMPTS', 'fixed': True, 'observation': '5 incorrect attempts persistently lock the code; a correct code cannot bypass the lock'})
        address = uuid.uuid4().hex + '@example.test'
        otp = get_code(address)
        proof = expect(200, 'POST', '/api/v1/auth/email/verify-code', {'email': address, 'verificationCode': otp})['verificationTicket']
        expect(400, 'POST', '/api/v1/auth/signup', {'email': address, 'password': password})
        expect(400, 'POST', '/api/v1/auth/signup', {'email': address, 'password': password, 'verificationTicket': 'incorrect-proof'})
        expect(201, 'POST', '/api/v1/auth/signup', {'email': address, 'password': password, 'verificationTicket': proof})
        owner = expect(200, 'POST', '/api/v1/auth/login', {'email': address, 'password': password})
        findings.append({'id': 'SIGNUP_PROOF', 'fixed': True, 'observation': 'Missing/wrong signup proof rejected; correct one-use proof succeeds'})
        token = owner['accessToken']
        other = register()
        for invalid in [{'height': -170}, {'weight': -60}, {'birthDate': '2999-01-01'}]:
            expect(400, 'PATCH', '/api/v1/users/me', invalid, token)
        profile = expect(200, 'PATCH', '/api/v1/users/me', {'height': 170, 'weight': 60, 'birthDate': '2000-01-01'}, token)
        assert profile['height'] == 170 and profile['weight'] == 60
        findings.append({'id': 'PROFILE_DOMAIN', 'fixed': True, 'observation': 'Nonpositive measurements and future birth date rejected; valid profile persists'})
        payload = json.loads((ROOT / 'backend/src/test/resources/posefeedback/squat-2x12-request.json').read_text(encoding='utf-8'))
        candidate = 'audit-' + uuid.uuid4().hex
        header = {'X-Candidate-Id': candidate}
        record = expect(201, 'POST', '/api/v1/exercise-records', payload, token, header)
        record_id = record['recordId']
        assert expect(201, 'POST', '/api/v1/exercise-records', payload, token, header)['recordId'] == record_id
        expect(404, 'GET', f'/api/v1/exercise-records/{record_id}', token=other['accessToken'])
        expect(401, 'GET', f'/api/v1/exercise-records/{record_id}')
        assert expect(200, 'GET', f'/api/v1/exercise-records/{record_id}', token=token)['poseMeasurements'] == payload['poseMeasurements']
        normal.append('Detailed record save/read, idempotency, ownership and missing-auth behavior passed')
        for count, expected in [(100, 201), (101, 400)]:
            large = copy.deepcopy(payload)
            large['repetitionCount'] = count
            large['sessionDetails']['goal'] = {'setCount': count, 'repetitionsPerSet': 1, 'holdDurationMsPerSet': None}
            large['sessionDetails']['sets'] = [{'setNumber': i, 'status': 'COMPLETED', 'repetitionCount': 1, 'holdDurationMs': None} for i in range(1, count + 1)]
            rep = copy.deepcopy(payload['poseMeasurements']['sets'][0]['repetitions'][0])
            large['poseMeasurements']['sets'] = [{'setNumber': i, 'repetitions': [rep]} for i in range(1, count + 1)]
            expect(expected, 'POST', '/api/v1/exercise-records', large, token, {'X-Candidate-Id': candidate + str(count)})
        findings.append({'id': 'GOAL_LIMIT', 'observation': '100 measured sets accepted; 101 rejected; Android input limit is covered by regression tests'})
        for index in range(2):
            oversized_time = {name: value for name, value in payload.items() if name not in ('sessionDetails', 'poseMeasurements')}
            oversized_time['durationMs'] = 9223372036854775807
            expect(400, 'POST', '/api/v1/exercise-records', oversized_time, other['accessToken'], {'X-Candidate-Id': candidate + '-duration-' + str(index)})
        expect(200, 'GET', '/api/v1/exercise-records/monthly-summary?month=2026-11&timezone=Asia%2FSeoul', token=other['accessToken'])
        findings.append({'id': 'STATS_OVERFLOW', 'observation': 'Long.MAX_VALUE duration rejected; monthly summary remains available'})
        routine_input = {'name': 'Audit routine', 'items': [{'exerciseType': 'SQUAT', 'goal': {'setCount': 1, 'repetitionsPerSet': 12, 'holdDurationMsPerSet': None}, 'restAfterMs': 30000}]}
        routine = expect(201, 'POST', '/api/v1/routines', routine_input, token)
        execution_key = base64.urlsafe_b64encode(secrets.token_bytes(32)).decode().rstrip('=')
        def start_execution(index):
            return http('POST', '/api/v1/routine-executions', {'startKey': f'audit-{index}', 'routineId': routine['routineId'],
                'routineRevision': routine['revision'], 'scope': 'ROUTINE'}, token, {'X-Execution-Key': execution_key})
        with ThreadPoolExecutor(max_workers=5) as pool: starts = list(pool.map(start_execution, range(5)))
        assert sorted(code for code, _ in starts) == [201, 409, 409, 409, 409]
        expect(409, 'DELETE', f'/api/v1/routines/{routine["routineId"]}?expectedRevision={routine["revision"]}', token=token)
        normal.append('Five concurrent routine starts allow exactly one active execution; active routine deletion blocked')
        # Sign a deliberately expired token with this isolated test server's randomly generated secret.
        def b64(value): return base64.urlsafe_b64encode(json.dumps(value, separators=(',', ':')).encode()).decode().rstrip('=')
        claims = json.loads(base64.urlsafe_b64decode(token.split('.')[1] + '=='))
        claims['iat'], claims['exp'] = int(time.time()) - 1800, int(time.time()) - 1
        unsigned = b64({'alg': 'HS256'}) + '.' + b64(claims)
        expired = unsigned + '.' + base64.urlsafe_b64encode(hmac.new(key, unsigned.encode(), hashlib.sha256).digest()).decode().rstrip('=')
        assert expect(401, 'GET', '/api/v1/users/me', token=expired)['code'] == 'AUTH_TOKEN_EXPIRED'
        rotated = expect(200, 'POST', '/api/v1/auth/reissue', {'refreshToken': owner['refreshToken']})
        expect(401, 'POST', '/api/v1/auth/reissue', {'refreshToken': owner['refreshToken']})
        expect(204, 'DELETE', '/api/v1/users/me', token=rotated['accessToken'])
        expect(403, 'GET', '/api/v1/users/me', token=rotated['accessToken'])
        normal.append('Expired JWT rejected, refresh rotates once, withdrawn account denied')
        report = {'findings': findings, 'normalChecks': normal, 'externalEmailSent': False, 'productionDataTouched': False}
        destination = ROOT / 'tools/audit/fix-http-results.json'
        destination.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
        print(json.dumps(report, ensure_ascii=False, indent=2), flush=True)
        print('Audit evidence:', destination, flush=True)
    finally:
        if server and server.poll() is None:
            server.terminate()
            try: server.wait(timeout=20)
            except subprocess.TimeoutExpired: server.kill(); server.wait(timeout=10)
        if database and database.poll() is None:
            subprocess.run([pg('pg_ctl'), '-D', str(data), '-m', 'fast', 'stop'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
        for process in reversed(processes):
            if process.poll() is None: process.kill(); process.wait(timeout=10)
        smtp.shutdown(); smtp.server_close()
        for handle in handles: handle.close()


if __name__ == '__main__': main()
