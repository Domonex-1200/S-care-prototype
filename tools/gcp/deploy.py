"""Cloud Shell/local gcloud deployment. Default is an offline plan, never a deployment.

No SDK Python packages required. Secret values travel through stdin or HTTPS bodies,
never command arguments, build sources, images, or the deployment result file.
"""
import argparse
import base64
import getpass
import json
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import warnings
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[2]
APIS = ["run.googleapis.com", "sqladmin.googleapis.com", "secretmanager.googleapis.com",
        "artifactregistry.googleapis.com", "cloudbuild.googleapis.com", "iam.googleapis.com",
        "logging.googleapis.com", "storage.googleapis.com"]


def cli(*args, data=None, missing_ok=False):
    # shell=False is deliberate. Do not log argv/stdout: secret access returns plaintext.
    executable = shutil.which("gcloud")
    if not executable:
        raise RuntimeError("gcloud is unavailable. Run this script in Google Cloud Shell.")
    result = subprocess.run([executable, *args, "--quiet"], input=data,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        error = result.stderr.decode("utf-8", errors="replace")
        denied = "PERMISSION_DENIED" in error or re.search(r"HTTPError\s+403\b", error)
        absent = "NOT_FOUND" in error or "not found" in error.lower() or re.search(r"HTTPError\s+404\b", error)
        if missing_ok and absent and not denied:
            return None
        raise RuntimeError(f"gcloud {' '.join(args[:2])} failed. Check account permissions/API enablement in Cloud Console.")
    return result.stdout.decode("utf-8").strip()


def get_json(*args, **kwargs):
    result = cli(*args, "--format=json", **kwargs)
    return None if result is None else json.loads(result)


def checked(value, pattern, description):
    if not re.fullmatch(pattern, value):
        raise ValueError(f"Invalid {description}.")
    return value


def configuration(args):
    project = checked(args.project, r"[a-z][a-z0-9-]{4,28}[a-z0-9]", "project ID")
    name = checked(args.name, r"[a-z][a-z0-9-]{0,16}[a-z0-9]", "resource prefix (2-18 chars)")
    region = checked(args.region, r"[a-z]+-[a-z]+[0-9]", "region")
    return dict(project=project, name=name, region=region, service=f"{name}-api",
                sql=f"{name}-postgres", repo=f"{name}-images", database="scare_db", db_user="scare_app",
                runtime=f"{name}-runtime@{project}.iam.gserviceaccount.com",
                builder=f"{name}-builder@{project}.iam.gserviceaccount.com")


def runtime_env(c, args):
    return {"SPRING_PROFILES_ACTIVE": "postgresql,smtp,gcp", "DB_URL": f"jdbc:postgresql:///{c['database']}",
            "DB_USERNAME": c["db_user"], "CLOUD_SQL_INSTANCE": f"{c['project']}:{c['region']}:{c['sql']}",
            "SMTP_HOST": args.smtp_host, "SMTP_PORT": str(args.smtp_port), "SMTP_FROM": args.smtp_from,
            "SMTP_STARTTLS": str(args.smtp_port != 465).lower(), "SMTP_SSL": str(args.smtp_port == 465).lower(),
            "POSE_AI_MODE": "member", "AIPLUS_MODEL": "gpt-6-sol", "AIPLUS_TIMEOUT": "180"}


def plan(c, args):
    return {**c, "deployed": False, "runtimeServiceAccount": c["runtime"], "runtime": {"cpu": 1, "memory": "1Gi", "min": 1, "max": 1,
            "cpuThrottling": False, "concurrency": 20}, "sqlVersion": "POSTGRES_17",
            "sqlTier": "db-f1-micro", "sqlHA": False, "sqlBackups": True,
            "secrets": ["db-password", "jwt-secret", "tigris-key", "smtp-username", "smtp-password"],
            "cost": "Always-on Cloud Run + Cloud SQL + storage/build/network charges. Not a zero-cost plan.",
            "environment": runtime_env(c, args)}


def iam_project(c, account, role):
    cli("projects", "add-iam-policy-binding", c["project"], f"--member=serviceAccount:{account}",
        f"--role={role}", "--condition=None", "--format=none")


def ensure_secret(c, suffix, factory):
    name = f"{c['name']}-{suffix}"
    if get_json("secrets", "describe", name, f"--project={c['project']}", missing_ok=True) is None:
        cli("secrets", "create", name, f"--project={c['project']}", "--replication-policy=automatic", "--format=none")
    versions = get_json("secrets", "versions", "list", name, f"--project={c['project']}",
                        "--filter=state:ENABLED", "--sort-by=~createTime", "--limit=1")
    if versions:
        version = versions[0]["name"].split("/")[-1]
    else:
        value = factory()
        if not value or not value.strip():
            raise ValueError(f"A nonempty value is required for {suffix}.")
        created = get_json("secrets", "versions", "add", name, f"--project={c['project']}",
                           "--data-file=-", data=value.encode("utf-8"))
        version = created["name"].split("/")[-1]
    cli("secrets", "add-iam-policy-binding", name, f"--project={c['project']}",
        f"--member=serviceAccount:{c['runtime']}", "--role=roles/secretmanager.secretAccessor", "--format=none")
    return name, version


def prompt_secret(label):
    # A redirected/noninteractive terminal must never fall back to visible input.
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        try:
            return getpass.getpass(label)
        except (getpass.GetPassWarning, EOFError):
            raise RuntimeError("Hidden secret entry requires an interactive Cloud Shell terminal.") from None


def local_secret_inputs(paths):
    """Read explicit local dotenv inputs as data, without executing or importing DB/JWT keys."""
    allowed = {"AIPLUS_API_KEY", "SMTP_USERNAME", "SMTP_PASSWORD", "SMTP_HOST", "SMTP_FROM", "SMTP_PORT"}
    values = {}
    for filename in paths:
        for line in Path(filename).read_text(encoding="utf-8-sig").splitlines():
            if not line.strip() or line.lstrip().startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            key, value = key.strip(), value.strip()
            if key not in allowed:
                continue
            if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
                value = value[1:-1]
            if value:
                values[key] = value
    return values


def create_db_user(c, secret_ref):
    users = get_json("sql", "users", "list", f"--instance={c['sql']}", f"--project={c['project']}")
    if any(u["name"] == c["db_user"] for u in users):
        return  # Never silently reset an existing database password.
    name, version = secret_ref
    password = cli("secrets", "versions", "access", version, f"--secret={name}", f"--project={c['project']}")
    token = cli("auth", "print-access-token")
    body = json.dumps({"name": c["db_user"], "password": password}).encode("utf-8")
    url = f"https://sqladmin.googleapis.com/sql/v1beta4/projects/{c['project']}/instances/{c['sql']}/users"
    request = urllib.request.Request(url, data=body, method="POST", headers={
        "Authorization": f"Bearer {token}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            operation = json.load(response)
    except urllib.error.HTTPError as error:
        raise RuntimeError(f"Database user creation failed (HTTP {error.code}); no secret was logged.") from None
    cli("sql", "operations", "wait", operation["name"], f"--project={c['project']}", "--timeout=300")


def prepare_build(destination, c, tag):
    # Explicit source allowlist. In particular, never upload ROOT/.env or Android/device/cache data.
    def ignored(folder, names):
        return [n for n in names if n in {"build", ".gradle", ".git", "logs", "local.properties"}
                or n.startswith(".env") or Path(n).suffix.lower() in {".key", ".pem", ".log", ".jks", ".keystore"}]
    shutil.copytree(ROOT / "backend", destination / "backend", ignore=ignored)
    shutil.copytree(ROOT / "database" / "migrations", destination / "database" / "migrations")
    image = f"{c['region']}-docker.pkg.dev/{c['project']}/{c['repo']}/backend:{tag}"
    config = {"steps": [{"name": "gcr.io/cloud-builders/docker", "args": ["build", "-f", "backend/Dockerfile", "-t", image, "."]}],
              "images": [image], "timeout": "1800s", "options": {"logging": "CLOUD_LOGGING_ONLY"},
              "serviceAccount": f"projects/{c['project']}/serviceAccounts/{c['builder']}"}
    (destination / "cloudbuild.json").write_text(json.dumps(config), encoding="utf-8")
    return image


def execute(c, args):
    inputs = local_secret_inputs(getattr(args, "secrets_env", []))
    if not args.smtp_host:
        args.smtp_host = inputs.get("SMTP_HOST", "")
    if not args.smtp_from:
        args.smtp_from = inputs.get("SMTP_FROM", "")
    if not args.smtp_host or not args.smtp_from:
        raise ValueError("--smtp-host and --smtp-from are required for deployment; local Mailpit cannot receive production mail.")
    checked(args.smtp_host, r"[A-Za-z0-9][A-Za-z0-9.-]+", "SMTP host")
    checked(args.smtp_from, r"[^\s<>@]+@[^\s<>@]+\.[^\s<>@]+", "SMTP sender address")
    account = cli("auth", "list", "--filter=status:ACTIVE", "--format=value(account)")
    if not account:
        raise RuntimeError("Sign in using Cloud Shell or gcloud auth login first.")
    project = get_json("projects", "describe", c["project"])
    billing = get_json("billing", "projects", "describe", c["project"])
    if not billing.get("billingEnabled"):
        raise RuntimeError("Billing is not enabled on the chosen project. Nothing was created.")
    print(f"Target project: {c['project']} ({project.get('name', '')}); region: {c['region']}", flush=True)
    cli("services", "enable", *APIS, f"--project={c['project']}")
    for account_id in (f"{c['name']}-runtime", f"{c['name']}-builder"):
        email = f"{account_id}@{c['project']}.iam.gserviceaccount.com"
        if get_json("iam", "service-accounts", "describe", email, f"--project={c['project']}", missing_ok=True) is None:
            cli("iam", "service-accounts", "create", account_id, f"--project={c['project']}")
    iam_project(c, c["runtime"], "roles/cloudsql.client")
    iam_project(c, c["builder"], "roles/logging.logWriter")
    iam_project(c, c["builder"], "roles/storage.objectViewer")
    if get_json("artifacts", "repositories", "describe", c["repo"], f"--location={c['region']}",
                f"--project={c['project']}", missing_ok=True) is None:
        cli("artifacts", "repositories", "create", c["repo"], "--repository-format=docker",
            f"--location={c['region']}", f"--project={c['project']}")
    cli("artifacts", "repositories", "add-iam-policy-binding", c["repo"], f"--location={c['region']}",
        f"--project={c['project']}", f"--member=serviceAccount:{c['builder']}", "--role=roles/artifactregistry.writer")
    print("Preparing version-pinned Secret Manager references (values are hidden).", flush=True)
    refs = {"DB_PASSWORD": ensure_secret(c, "db-password", lambda: secrets.token_urlsafe(32)),
            "JWT_SECRET": ensure_secret(c, "jwt-secret", lambda: base64.b64encode(secrets.token_bytes(32)).decode()),
            "AIPLUS_API_KEY": ensure_secret(c, "tigris-key", lambda: inputs.get("AIPLUS_API_KEY") or prompt_secret("Tigris API key: ")),
            "SMTP_USERNAME": ensure_secret(c, "smtp-username", lambda: inputs.get("SMTP_USERNAME") or prompt_secret("SMTP username: ")),
            "SMTP_PASSWORD": ensure_secret(c, "smtp-password", lambda: inputs.get("SMTP_PASSWORD") or prompt_secret("SMTP app password: "))}
    instance = get_json("sql", "instances", "describe", c["sql"], f"--project={c['project']}", missing_ok=True)
    if instance is None:
        print("Creating PostgreSQL 17 (may take several minutes).", flush=True)
        cli("sql", "instances", "create", c["sql"], f"--project={c['project']}", f"--region={c['region']}",
            "--database-version=POSTGRES_17", "--edition=ENTERPRISE", "--tier=db-f1-micro", "--availability-type=ZONAL",
            "--storage-size=10GB", "--storage-type=SSD", "--storage-auto-increase", "--storage-auto-increase-limit=30",
            "--backup-start-time=18:00", "--enable-point-in-time-recovery", "--deletion-protection", "--assign-ip",
            "--connector-enforcement=REQUIRED", "--server-ca-mode=GOOGLE_MANAGED_INTERNAL_CA")
    else:
        if instance.get("databaseVersion") != "POSTGRES_17" or instance.get("region") != c["region"]:
            raise RuntimeError("Existing Cloud SQL instance does not match this PostgreSQL 17/region plan; use a dedicated prefix.")
    if get_json("sql", "databases", "describe", c["database"], f"--instance={c['sql']}",
                f"--project={c['project']}", missing_ok=True) is None:
        cli("sql", "databases", "create", c["database"], f"--instance={c['sql']}", f"--project={c['project']}")
    create_db_user(c, refs["DB_PASSWORD"])
    tag = datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S") + "-" + secrets.token_hex(3)
    with tempfile.TemporaryDirectory(prefix="scare-cloud-") as folder:
        staging = Path(folder)
        image = prepare_build(staging, c, tag)
        print("Building the backend-only source in Cloud Build.", flush=True)
        cli("builds", "submit", str(staging), f"--project={c['project']}", "--config=" + str(staging / "cloudbuild.json"))
        env_file = staging / "runtime-env.json"
        env_file.write_text(json.dumps(runtime_env(c, args)), encoding="utf-8")
        digest = cli("artifacts", "docker", "images", "describe", image, f"--project={c['project']}",
                     "--format=value(image_summary.digest)")
        if not re.fullmatch(r"sha256:[a-f0-9]{64}", digest):
            raise RuntimeError("Could not resolve the immutable image digest.")
        immutable_image = image.rsplit(":", 1)[0] + "@" + digest
        mappings = ",".join(f"{key}={name}:{version}" for key, (name, version) in refs.items())
        print("Deploying HTTPS API with always-allocated CPU and one minimum instance.", flush=True)
        cli("run", "deploy", c["service"], f"--project={c['project']}", f"--region={c['region']}",
            f"--image={immutable_image}", f"--service-account={c['runtime']}", "--execution-environment=gen2",
            "--allow-unauthenticated", "--ingress=all", "--port=8080", "--cpu=1", "--memory=1Gi",
            "--no-cpu-throttling", "--min=1", "--max=1", "--concurrency=20", "--timeout=300",
            f"--env-vars-file={env_file}", f"--set-secrets={mappings}",
            "--startup-probe=httpGet.path=/status/live,httpGet.port=8080,initialDelaySeconds=5,periodSeconds=5,timeoutSeconds=3,failureThreshold=40",
            "--liveness-probe=httpGet.path=/status/live,httpGet.port=8080,periodSeconds=30,timeoutSeconds=3,failureThreshold=3")
    service = get_json("run", "services", "describe", c["service"], f"--project={c['project']}", f"--region={c['region']}")
    url = service["status"]["url"]
    with urllib.request.urlopen(url + "/status/live", timeout=30) as response:
        if json.load(response) != {"status": "UP"}:
            raise RuntimeError("HTTPS process health verification failed.")
    output = ROOT / "dist"
    output.mkdir(exist_ok=True)
    report = {"deployed": True, "project": c["project"], "region": c["region"], "service": c["service"],
              "url": url, "revision": service["status"]["latestReadyRevisionName"], "image": immutable_image,
              "secretVersions": {key: f"{name}:{version}" for key, (name, version) in refs.items()},
              "httpsProcessHealth": "PASSED", "endToEndUserFlow": "NOT_RUN",
              "createdAt": datetime.now(timezone.utc).isoformat()}
    (output / "gcp-deployment.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(f"Deployed: {url}\nNext: build the Android test APK with this HTTPS URL; verify SMTP/signup/records/AI on device.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True, help="Your Google Cloud PROJECT ID (not display name)")
    parser.add_argument("--name", default="scare")
    parser.add_argument("--region", default="asia-northeast3")
    parser.add_argument("--smtp-host", default="")
    parser.add_argument("--smtp-from", default="")
    parser.add_argument("--smtp-port", type=int, choices=[465, 587], default=587)
    parser.add_argument("--secrets-env", action="append", default=[], metavar="LOCAL_FILE",
                        help="Read server-only Tigris/SMTP inputs locally; repeat for .env and .env.smtp. Never upload these files.")
    parser.add_argument("--execute", action="store_true", help="Create paid resources and deploy; default only prints the plan")
    args = parser.parse_args()
    try:
        c = configuration(args)
        print(json.dumps(plan(c, args), indent=2), flush=True)
        if args.execute:
            execute(c, args)
        else:
            print("PLAN ONLY: no gcloud commands, network calls, resources, or charges were created.")
    except (RuntimeError, ValueError, OSError) as error:
        # Do not dump environment, tokens, SQL payloads or subprocess outputs in a traceback.
        print(f"Stopped: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
