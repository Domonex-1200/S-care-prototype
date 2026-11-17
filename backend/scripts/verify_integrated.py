"""Real PostgreSQL + local SMTP + HTTP/restart verification; sends no external mail.
Run after bootJar: python backend/scripts/verify_integrated.py --pg-bin PATH_TO_POSTGRES_BIN
Creates a separate cluster under .build-tools/integration; existing databases are untouched.
"""
import argparse
import base64
import copy
import email.policy
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import socketserver
import subprocess
import threading
import time
import urllib.error
import urllib.request
import uuid
from email.parser import BytesParser

ROOT = Path(__file__).resolve().parents[2]
HIDDEN = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0


def unused_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


class CaptureSmtp(socketserver.StreamRequestHandler):
    def handle(self):
        self.wfile.write(b"220 local-test ESMTP\r\n")
        while line := self.rfile.readline(65536):
            verb = line.split(b" ", 1)[0].strip().upper()
            if verb in (b"EHLO", b"HELO"):
                self.wfile.write(b"250 local-test\r\n")
            elif verb == b"DATA":
                self.wfile.write(b"354 End with dot\r\n")
                data = bytearray()
                while (line := self.rfile.readline(65536)) not in (b".\r\n", b""):
                    data.extend(line[1:] if line.startswith(b"..") else line)
                self.server.messages.append(BytesParser(policy=email.policy.default).parsebytes(bytes(data)))
                self.wfile.write(b"250 Accepted\r\n")
            elif verb == b"QUIT":
                self.wfile.write(b"221 Bye\r\n")
                return
            else:
                self.wfile.write(b"250 OK\r\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pg-bin", type=Path, required=True)
    parser.add_argument("--tigris-live", action="store_true", help="Send one synthetic workout through the real Tigris GPT gateway; requires AIPLUS_API_KEY")
    parser.add_argument("--member-ai-tests", action="store_true", help="Run mocked GPT member flow on the isolated PostgreSQL DB and verify AI persistence after restart")
    parser.add_argument("--upgrade-auth-tickets", action="store_true", help="Previous server uses the V3 verification-ticket contract")
    parser.add_argument("--upgrade-from-jar", type=Path, help="Optional previous V2 build for migration verification")
    parser.add_argument("--java", default=shutil.which("java"))
    args = parser.parse_args()
    assert args.java, "Java 21 is required"
    if args.tigris_live and args.member_ai_tests: parser.error("Choose mock PostgreSQL verification OR real Tigris, not both")
    if args.tigris_live and not os.environ.get("AIPLUS_API_KEY", "").strip(): parser.error("AIPLUS_API_KEY is required; never pass it as a command-line argument")
    pg_bin = args.pg_bin.resolve()
    def pg(name):
        path = pg_bin / (name + (".exe" if os.name == "nt" else ""))
        assert path.is_file(), f"Missing {path}"
        return str(path)
    jar = ROOT / "backend/build/libs/backend-0.0.1-SNAPSHOT.jar"
    assert jar.is_file(), "Run backend/gradlew bootJar first"
    work = ROOT / ".build-tools/integration" / uuid.uuid4().hex
    work.mkdir(parents=True)
    data = work / "pgdata"
    pg_port, api_port = unused_port(), unused_port()
    smtp = socketserver.ThreadingTCPServer(("127.0.0.1", 0), CaptureSmtp)
    smtp.daemon_threads = True
    smtp.messages = []
    threading.Thread(target=smtp.serve_forever, daemon=True).start()
    processes, handles, evidence, otp_codes = [], [], [], []
    server, database = None, None
    environment = dict(os.environ, POSE_AI_MODE="member" if args.tigris_live else "disabled", SPRING_PROFILES_ACTIVE="postgresql,smtp",
        DB_URL=f"jdbc:postgresql://127.0.0.1:{pg_port}/scare_db", DB_USERNAME="scare_user", DB_PASSWORD="",
        JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
        SMTP_HOST="127.0.0.1", SMTP_PORT=str(smtp.server_address[1]), SMTP_USERNAME="", SMTP_PASSWORD="",
        SMTP_FROM="no-reply@scare.test", SERVER_PORT=str(api_port))
    base = f"http://127.0.0.1:{api_port}"

    def launch(command, log_name):
        log = (work / log_name).open("ab")
        handles.append(log)
        process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT,
            env=environment, creationflags=HIDDEN)
        processes.append(process)
        return process

    def stop(process):
        if process is not None and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=20)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)

    def wait_until(check, process, label, timeout=90):
        end = time.monotonic() + timeout
        while time.monotonic() < end:
            if process.poll() is not None:
                raise AssertionError(f"{label} exited; inspect {work}")
            if check():
                return
            time.sleep(0.25)
        raise AssertionError(f"{label} timed out; inspect {work}")

    def http(method, path, body=None, token=None, candidate=None, expected=200):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        if candidate:
            headers["X-Candidate-Id"] = candidate
        request = urllib.request.Request(base + path, method=method, headers=headers,
            data=None if body is None else json.dumps(body).encode())
        try:
            with urllib.request.urlopen(request, timeout=15) as response:
                status, raw = response.status, response.read()
        except urllib.error.HTTPError as error:
            status, raw = error.code, error.read()
        assert status == expected, f"{method} {path}: expected {expected}, got {status}"
        return json.loads(raw) if raw else None

    def ready():
        try:
            with urllib.request.urlopen(base + "/v3/api-docs", timeout=2) as response:
                return response.status == 200
        except (urllib.error.URLError, TimeoutError, OSError):
            return False

    def start_db(log_name):
        process = launch([pg("postgres"), "-D", str(data), "-p", str(pg_port), "-h", "127.0.0.1"], log_name)
        def accepting():
            return subprocess.run([pg("pg_isready"), "-h", "127.0.0.1", "-p", str(pg_port), "-U", "scare_user"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN).returncode == 0
        wait_until(accepting, process, "PostgreSQL")
        return process

    def start_server(log_name, artifact=None):
        process = launch([args.java, "-jar", str(artifact or jar), "--spring.mail.properties.mail.smtp.auth=false",
            "--spring.mail.properties.mail.smtp.starttls.enable=false",
            "--spring.mail.properties.mail.smtp.starttls.required=false", "--logging.level.root=WARN"], log_name)
        wait_until(ready, process, "Backend")
        return process

    def account():
        address, password = uuid.uuid4().hex + "@example.test", "Test-only-" + secrets.token_hex(12)
        before = len(smtp.messages)
        http("POST", "/api/v1/auth/email/send-code", {"email": address}, expected=204)
        assert len(smtp.messages) == before + 1
        message = smtp.messages[-1]
        assert message["To"] == address
        code = re.search(r"\b\d{6}\b", message.get_body(preferencelist=("plain",)).get_content()).group()
        otp_codes.append(code)
        http("POST", "/api/v1/auth/email/send-code", {"email": address}, expected=429)
        proof = http("POST", "/api/v1/auth/email/verify-code", {"email": address, "verificationCode": code}, expected=200)["verificationTicket"]
        http("POST", "/api/v1/auth/email/verify-code", {"email": address, "verificationCode": code}, expected=400)
        http("POST", "/api/v1/auth/signup", {"email": address, "password": password, "verificationTicket": proof}, expected=201)
        tokens = http("POST", "/api/v1/auth/login", {"email": address, "password": password})
        return address, password, tokens["accessToken"]

    try:
        print("Initializing isolated PostgreSQL cluster", flush=True)
        with (work / "initdb.log").open("wb") as output:
            subprocess.run([pg("initdb"), "-D", str(data), "-U", "scare_user", "-A", "trust",
                "--encoding=UTF8", "--locale=C"], stdout=output, stderr=subprocess.STDOUT,
                creationflags=HIDDEN, check=True, timeout=180)
        database = start_db("postgres-first.log")
        subprocess.run([pg("createdb"), "-h", "127.0.0.1", "-p", str(pg_port), "-U", "scare_user", "scare_db"],
            check=True, creationflags=HIDDEN)
        if args.upgrade_from_jar:
            previous = args.upgrade_from_jar.resolve()
            assert previous.is_file()
            server = start_server("backend-v2.log", previous)
            legacy_address = uuid.uuid4().hex + "@example.test"
            legacy_password = "Migration-test-" + secrets.token_hex(12)
            http("POST", "/api/v1/auth/email/send-code", {"email": legacy_address}, expected=204)
            legacy_code = re.search(r"\b\d{6}\b", smtp.messages[-1].get_body(preferencelist=("plain",)).get_content()).group()
            legacy_proof = http("POST", "/api/v1/auth/email/verify-code", {"email": legacy_address, "verificationCode": legacy_code}, expected=200 if args.upgrade_auth_tickets else 204)
            legacy_signup = {"email": legacy_address, "password": legacy_password}
            if args.upgrade_auth_tickets: legacy_signup["verificationTicket"] = legacy_proof["verificationTicket"]
            http("POST", "/api/v1/auth/signup", legacy_signup, expected=201)
            legacy_token = http("POST", "/api/v1/auth/login", {"email": legacy_address, "password": legacy_password})["accessToken"]
            sample = json.loads((ROOT / "backend/src/test/resources/posefeedback/squat-2x12-request.json").read_text(encoding="utf-8"))
            legacy_record = http("POST", "/api/v1/exercise-records", sample, legacy_token, "migration-old", expected=201)
            pending_address = uuid.uuid4().hex + "@example.test"
            http("POST", "/api/v1/auth/email/send-code", {"email": pending_address}, expected=204)
            pending_code = re.search(r"\b\d{6}\b", smtp.messages[-1].get_body(preferencelist=("plain",)).get_content()).group()
            http("POST", "/api/v1/auth/email/verify-code", {"email": pending_address, "verificationCode": pending_code}, expected=200 if args.upgrade_auth_tickets else 204)
            stop(server)
        server = start_server("backend-first.log")
        if args.upgrade_from_jar:
            assert http("GET", "/api/v1/exercise-records/" + str(legacy_record["recordId"]), token=legacy_token) == legacy_record
            assert http("POST", "/api/v1/auth/login", {"email": legacy_address, "password": legacy_password})["accessToken"]
            http("POST", "/api/v1/auth/signup", {"email": pending_address, "password": legacy_password}, expected=400)
            evidence.append(("V3 to V4" if args.upgrade_auth_tickets else "V2 to V4") + " upgrade preserves existing accounts/records and rejects proofless signup")

        evidence.append("PostgreSQL Flyway V1/V2/V3/V4 and Hibernate validate passed")
        address, password, token = account()
        _, _, other_token = account()
        evidence.append("Local SMTP delivery, resend cooldown, single-use verification, signup and login passed")
        fixture = json.loads((ROOT / "backend/src/test/resources/posefeedback/squat-2x12-request.json").read_text(encoding="utf-8"))
        candidate, path = "restart-" + uuid.uuid4().hex, "/api/v1/exercise-records"
        record = http("POST", path, fixture, token, candidate, expected=201)
        record_id = record["recordId"]
        saved_records = {record_id: record}
        assert record["poseMeasurements"] == fixture["poseMeasurements"]
        assert record["sessionDetails"] == fixture["sessionDetails"]
        assert http("POST", path, fixture, token, candidate, expected=201)["recordId"] == record_id
        altered = copy.deepcopy(fixture)
        altered["poseMeasurements"]["sets"][0]["repetitions"][0]["lowest"]["KNEE"] += 1
        http("POST", path, altered, token, candidate, expected=409)
        http("GET", f"{path}/{record_id}", token=other_token, expected=404)
        http("GET", f"{path}/{record_id}", expected=401)
        invalid = copy.deepcopy(fixture)
        invalid["poseMeasurements"]["sets"][0]["repetitions"][0]["lowest"]["KNEE"] = 181
        http("POST", path, invalid, token, candidate + "-invalid", expected=400)
        evidence.append("24 reps / 2 sets / angles: save, retry, conflict, ownership and validation passed")
        for exercise in ("lunge", "push_up", "plank"):
            measurements = json.loads((ROOT / f"backend/src/test/resources/posefeedback/{exercise}.json").read_text(encoding="utf-8"))
            hold = exercise == "plank"
            payload = copy.deepcopy(fixture)
            payload.update(exerciseType=measurements["exerciseType"], repetitionCount=None if hold else 1,
                holdDurationMs=12000 if hold else None, poseMeasurements=measurements)
            payload["sessionDetails"] = {"schemaVersion": 1, "endReason": "GOAL_COMPLETED",
                "goal": {"setCount": 1, "repetitionsPerSet": None if hold else 1,
                    "holdDurationMsPerSet": 12000 if hold else None},
                "sets": [{"setNumber": 1, "status": "COMPLETED", "repetitionCount": None if hold else 1,
                    "holdDurationMs": 12000 if hold else None}]}
            saved = http("POST", path, payload, token, candidate + "-" + exercise, expected=201)
            assert saved["poseMeasurements"] == measurements
            saved_records[saved["recordId"]] = saved
        evidence.append("All four exercises: repetition angles and plank hold ranges stored in PostgreSQL")
        print("Restarting backend and PostgreSQL, then checking saved details", flush=True)
        stop(server)
        subprocess.run([pg("pg_ctl"), "-D", str(data), "-m", "fast", "stop"], check=True,
            stdout=subprocess.DEVNULL, creationflags=HIDDEN)
        database.wait(timeout=20)
        database = start_db("postgres-restarted.log")
        server = start_server("backend-restarted.log")
        assert http("GET", f"{path}/{record_id}", token=token) == record
        for saved_id, saved in saved_records.items():
            assert http("GET", f"{path}/{saved_id}", token=token) == saved
        fresh = http("POST", "/api/v1/auth/login", {"email": address, "password": password})
        assert fresh["accessToken"]
        listing = http("GET", path, token=token)
        assert listing["totalElements"] == 4 and "poseMeasurements" not in listing["content"][0]
        assert http("POST", path, fixture, token, candidate, expected=201)["recordId"] == record_id
        evidence.append("Backend AND PostgreSQL restart: login, JWT, full details and idempotency preserved")
        history = subprocess.check_output([pg("psql"), "-h", "127.0.0.1", "-p", str(pg_port), "-U", "scare_user",
            "-d", "scare_db", "-Atc", 'select version from flyway_schema_history where success order by installed_rank'],
            creationflags=HIDDEN, text=True)
        assert history.split() == ["1", "2", "3", "4"]
        if args.tigris_live:
            # Drain pre-consent jobs first, so exactly one record is explicitly requested.
            deadline = time.monotonic() + 30
            while any(http("GET", f"{path}/{rid}/pose-evaluation", token=token)["evaluationStatus"] in ("QUEUED", "RUNNING") for rid in saved_records):
                assert time.monotonic() < deadline, "Pre-consent worker did not settle"
                time.sleep(.5)
            consent_path = "/api/v1/users/me/ai-feedback-consent"
            consent = http("GET", consent_path, token=token)
            assert consent["available"], "Tigris server configuration missing or unsupported GPT model"
            http("PUT", consent_path, {"enabled":True,"policyVersion":consent["policyVersion"]}, token=token)
            http("POST", f"{path}/{record_id}/pose-evaluation", {}, token=token, expected=202)
            print("Waiting for real Tigris GPT feedback on synthetic measurements", flush=True)
            deadline = time.monotonic() + 660
            while True:
                live = http("GET", f"{path}/{record_id}/pose-evaluation", token=token)
                if live["evaluationStatus"] not in ("QUEUED", "RUNNING"): break
                assert time.monotonic() < deadline, "Real Tigris request did not finish"
                time.sleep(2)
            assert live["aiStatus"] == "READY" and live["feedback"], "Real Tigris did not return accepted coaching; inspect status without exposing keys"
            stop(server)
            subprocess.run([pg("pg_ctl"), "-D", str(data), "-m", "fast", "stop"], check=True,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
            database.wait(timeout=20); database = start_db("postgres-live-restarted.log")
            server = start_server("backend-live-restarted.log")
            assert http("GET", f"{path}/{record_id}/pose-evaluation", token=token) == live
            assert http("GET", consent_path, token=token)["enabled"]
            evidence.append("REAL Tigris GPT gateway: validated coaching for synthetic measurements saved and read after DB/server restart")
        if args.member_ai_tests:
            stop(server)
            test_env = dict(environment, SCARE_ISOLATED_AI_PG="true", GRADLE_USER_HOME=str(ROOT / ".build-tools/gradle"))
            print("Checking consent and mocked GPT feedback on isolated PostgreSQL", flush=True)
            with (work / "member-ai-tests.log").open("wb") as output:
                subprocess.run([str(ROOT / "backend/gradlew.bat") if os.name == "nt" else str(ROOT / "backend/gradlew"),
                    "memberAiPostgresTest", "-I", "../tools/audit/member-ai-postgres.init.gradle", "--offline", "--no-daemon", "--console=plain"],
                    cwd=ROOT / "backend", env=test_env, stdout=output, stderr=subprocess.STDOUT,
                    creationflags=HIDDEN, timeout=240, check=True)
            query = "select e.record_id,e.owner_id,u.email from pose_evaluations e join users u on u.id=e.owner_id where e.ai_json like '%READY%' order by e.record_id limit 1"
            result = subprocess.check_output([pg("psql"), "-h", "127.0.0.1", "-p", str(pg_port), "-U", "scare_user",
                "-d", "scare_db", "-Atc", query], creationflags=HIDDEN, text=True).strip().split("|")
            assert len(result) == 3
            ai_id, ai_owner, ai_email = result
            subprocess.run([pg("pg_ctl"), "-D", str(data), "-m", "fast", "stop"], check=True,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
            database.wait(timeout=20)
            database = start_db("postgres-ai-restarted.log")
            server = start_server("backend-ai-restarted.log")
            def encoded(value):
                return base64.urlsafe_b64encode(json.dumps(value,separators=(",", ":")).encode()).decode().rstrip("=")
            unsigned = encoded({"alg":"HS256"}) + "." + encoded({"sub":ai_owner,"userId":int(ai_owner),"email":ai_email,
                "role":"ROLE_USER","tokenType":"ACCESS","iat":int(time.time()),"exp":int(time.time())+300})
            signature = base64.urlsafe_b64encode(hmac.new(base64.b64decode(environment["JWT_SECRET"]),unsigned.encode(),hashlib.sha256).digest()).decode().rstrip("=")
            ai_token = unsigned + "." + signature
            persisted = http("GET", f"/api/v1/exercise-records/{ai_id}/pose-evaluation", token=ai_token)
            assert persisted["aiStatus"] == "READY" and persisted["feedback"] and persisted["model"] == "gpt-6-sol"
            assert persisted["score"] is None
            assert http("GET", "/api/v1/users/me/ai-feedback-consent", token=ai_token)["enabled"]
            evidence.append("Four member exercises: validated mock GPT feedback, consent/revoke/withdraw/ownership checks passed on PostgreSQL")
            evidence.append("PostgreSQL AND server restarted: member consent and AI feedback remain readable via authenticated API")
        for log in work.glob("backend*.log"):
            content = log.read_text(encoding="utf-8", errors="replace")
            assert all(code not in content for code in otp_codes), "Verification code leaked to server log"
        report = {"status": "passed", "checks": evidence, "externalEmailSent": False,
            "dockerComposeExecuted": False, "deviceCameraVerified": False, "realTigrisCalled": args.tigris_live}
        (work / "result.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(json.dumps(report, ensure_ascii=False, indent=2), flush=True)
        print("Evidence:", work / "result.json", flush=True)
    finally:
        stop(server)
        if database is not None and database.poll() is None:
            subprocess.run([pg("pg_ctl"), "-D", str(data), "-m", "fast", "stop"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=HIDDEN)
        for process in reversed(processes):
            stop(process)
        smtp.shutdown()
        smtp.server_close()
        for handle in handles:
            handle.close()


if __name__ == "__main__":
    main()
