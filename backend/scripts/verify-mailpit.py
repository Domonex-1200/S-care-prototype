#!/usr/bin/env python3
"""Exercise Spring -> SMTP -> Mailpit -> verify -> signup; never prints codes/tokens.

Only use disposable demo data. No Mailpit write API is used.
"""
import argparse
import json
import re
import time
import uuid
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def request(base, path, body=None):
    data = None if body is None else json.dumps(body).encode()
    req = Request(base.rstrip("/") + path, data=data,
                  headers={"Content-Type": "application/json"})
    try:
        with urlopen(req, timeout=15) as response:
            return response.status, response.read(), response.headers
    except HTTPError as error:
        return error.code, error.read(), error.headers


def check(condition, description):
    if not condition:
        raise SystemExit("FAIL: " + description)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api", default="http://127.0.0.1:8080")
    parser.add_argument("--mailpit", default="http://127.0.0.1:8025")
    args = parser.parse_args()
    for domain in ("example.com", "gmail.com"):
        email = "scare-demo-" + uuid.uuid4().hex + "@" + domain
        status, body, _ = request(args.api, "/api/v1/auth/email/send-code", {"email": email})
        check(status == 204 and not body, "send-code must return empty 204")
        message = None
        for _ in range(30):
            status, body, _ = request(args.mailpit, "/api/v1/messages")
            check(status == 200, "Mailpit message list")
            messages = json.loads(body)["messages"]
            match = next((m for m in messages if any(t["Address"] == email for t in m["To"])), None)
            if match:
                status, body, _ = request(args.mailpit, "/api/v1/message/" + match["ID"])
                check(status == 200, "Mailpit received message")
                message = json.loads(body)
                break
            time.sleep(0.1)
        check(message is not None, "Spring SMTP message arrival")
        match = re.search(r"(?<![0-9])[0-9]{6}(?![0-9])", message.get("Text", ""))
        check(match is not None, "six digit code in SMTP message")
        code = match.group()
        status, body, headers = request(args.api, "/api/v1/auth/email/send-code", {"email": email.upper()})
        check(status == 429 and int(headers.get("Retry-After", "0")) > 0, "server cooldown")
        check(json.loads(body)["code"] == "EMAIL_RESEND_TOO_SOON", "cooldown error format")
        verification = {"email": email.upper(), "verificationCode": code}
        status, body, _ = request(args.api, "/api/v1/auth/email/verify-code", verification)
        check(status == 200 and len(json.loads(body)["verificationTicket"]) == 43, "verify-code proof")
        proof = json.loads(body)["verificationTicket"]
        status, body, _ = request(args.api, "/api/v1/auth/email/verify-code", verification)
        check(status == 400 and json.loads(body)["code"] == "EMAIL_INVALID_CODE", "single use")
        credentials = {"email": email, "password": "demo-password-" + uuid.uuid4().hex}
        status, body, _ = request(args.api, "/api/v1/auth/signup", {**credentials, "verificationTicket": proof})
        check(status == 201 and json.loads(body)["email"] == email, "signup persistence")
        status, body, _ = request(args.api, "/api/v1/auth/login", credentials)
        check(status == 200 and json.loads(body)["tokenType"] == "Bearer", "signup usable for login")
        print(json.dumps({"recipientDomain": domain, "smtpReceived": True,
                          "sendStatus": 204, "cooldownStatus": 429, "verifyStatus": 200,
                          "replayStatus": 400, "signupStatus": 201, "loginStatus": 200}))


if __name__ == "__main__":
    main()
