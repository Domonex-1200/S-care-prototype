#!/usr/bin/env python3
"""Explicit local-only HTTP client. Does not load AI credentials, run Gradle, or log response bodies."""
import argparse
import getpass
import json
import os
from pathlib import Path
import re
import sys
import time
import urllib.error
import urllib.request
import uuid


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--register', action='store_true', help='Use existing dev email verification/signup before login')
    args = parser.parse_args()
    email = os.environ.get('AIPLUS_SYNTHETIC_EMAIL', '')
    if not re.fullmatch(r'aiplus-synthetic-[a-zA-Z0-9._-]+@example\.com', email):
        sys.exit('Set the designated AIPLUS_SYNTHETIC_EMAIL test account first.')
    port = int(os.environ.get('SCARE_SYNTHETIC_PORT', '18081'))
    if not 1024 <= port <= 65535:
        sys.exit('Invalid local port.')
    base = f'http://127.0.0.1:{port}'
    password = getpass.getpass('Synthetic S-care account password (never the AI+ key): ')

    def call(method, path, body=None, token=None, candidate=None):
        headers = {'Content-Type': 'application/json'}
        if token:
            headers['Authorization'] = 'Bearer ' + token
        if candidate:
            headers['X-Candidate-Id'] = candidate
        request = urllib.request.Request(base + path, method=method, headers=headers,
                                         data=None if body is None else json.dumps(body).encode('utf-8'))
        try:
            with urllib.request.urlopen(request, timeout=15) as response:
                content = response.read()
                return json.loads(content) if content else None
        except urllib.error.HTTPError as error:
            sys.exit(f'Local S-care HTTP failure: {error.code}; inspect setup without dumping bodies/tokens.')
        except (OSError, ValueError):
            sys.exit('Local S-care request failed; check the running server and profile.')

    if args.register:
        call('POST', '/api/v1/auth/email/send-code', {'email': email})
        code = getpass.getpass('Existing local dev verification code from the server console: ')
        proof = call('POST', '/api/v1/auth/email/verify-code', {'email': email, 'verificationCode': code})['verificationTicket']
        call('POST', '/api/v1/auth/signup', {'email': email, 'password': password, 'verificationTicket': proof})
    credentials = call('POST', '/api/v1/auth/login', {'email': email, 'password': password})
    token = credentials['accessToken']
    fixture = json.loads((Path(__file__).resolve().parents[1] / 'src/test/resources/posefeedback/squat-2x12-request.json').read_text())
    candidate = 'aiplus-live-' + str(uuid.uuid4())
    saved = call('POST', '/api/v1/exercise-records', fixture, token, candidate)
    record_id = saved['recordId']
    # Exactly one POST of a new candidate. No AI retry or replay of a previous mock evaluation.
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        result = call('GET', f'/api/v1/exercise-records/{record_id}/pose-evaluation', token=token)
        if result['evaluationStatus'] in ('QUEUED', 'RUNNING'):
            time.sleep(2)
            continue
        print(json.dumps({'evaluationStatus': result['evaluationStatus'], 'aiStatus': result['aiStatus'],
                          'promptVersion': result.get('promptVersion'), 'sameRecordId': result['recordId'] == record_id}))
        if result['aiStatus'] != 'READY':
            sys.exit('Live validation did not publish AI advice. HTTP failure and response-validation failure are distinct; inspect metadata logs.')
        accepted = any('s2-r3-lowest-KNEE' in f['evidenceIds'] and '무릎을 조금 더 굽혀' in f['message']
                       for f in result['feedback'])
        if result['score'] != 99 or result['promptVersion'] != 'pose-ko-2' or not accepted:
            sys.exit('Unexpected validated result; do not count this as a live success.')
        print('Validated AI-authored advice and same-record lookup confirmed; correlate with real AI+ HTTP metadata in the bootJar server log.')
        return
    sys.exit('Polling timed out; the server job remains independent of this client.')


if __name__ == '__main__':
    main()
