"""Offline deployment safety tests. No Google credentials or network required."""
import argparse
import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import deploy


def args(**overrides):
    values = dict(project="scare-example-12345", name="scare", region="asia-northeast3",
                  smtp_host="smtp.example.com", smtp_from="coach@example.com", smtp_port=587)
    values.update(overrides)
    return argparse.Namespace(**values)


class DeploymentSafetyTests(unittest.TestCase):
    def test_cloud_sql_http_404_is_missing_but_permission_denied_is_not(self):
        with patch.object(deploy.shutil, 'which', return_value='gcloud'):
            missing = unittest.mock.Mock(returncode=1, stdout=b'', stderr=b'HTTPError 404: The Cloud SQL instance does not exist.')
            with patch.object(deploy.subprocess, 'run', return_value=missing):
                self.assertIsNone(deploy.cli('sql', 'instances', 'describe', 'test', missing_ok=True))
            denied = unittest.mock.Mock(returncode=1, stdout=b'', stderr=b'HTTPError 403: PERMISSION_DENIED (not found or no access).')
            with patch.object(deploy.subprocess, 'run', return_value=denied):
                with self.assertRaises(RuntimeError):
                    deploy.cli('sql', 'instances', 'describe', 'test', missing_ok=True)

    def test_local_inputs_are_data_and_cannot_reuse_cloud_database_or_jwt_secrets(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'inputs.env'
            path.write_text('# private input\nAIPLUS_API_KEY="CANARY_KEY"\nSMTP_PASSWORD=$(NEVER_EXECUTE)\n'
                            'JWT_SECRET=local-jwt\nPOSTGRES_PASSWORD=local-db\nDB_PASSWORD=other-db\n', encoding='utf-8')
            self.assertEqual({'AIPLUS_API_KEY':'CANARY_KEY', 'SMTP_PASSWORD':'$(NEVER_EXECUTE)'},
                             deploy.local_secret_inputs([path]))

    def test_default_plan_does_not_invoke_cloud_or_get_credentials(self):
        with patch("sys.argv", ["deploy.py", "--project", "scare-example-12345"]), \
                patch.object(deploy, "cli", side_effect=AssertionError("Cloud must not be called")), \
                contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(0, deploy.main())
        self.assertIn("PLAN ONLY", output.getvalue())

    def test_missing_smtp_stops_before_any_cloud_operation(self):
        a = args(smtp_host="")
        with patch.object(deploy, "cli", side_effect=AssertionError("No cloud operation allowed")):
            with self.assertRaisesRegex(ValueError, "smtp-host"):
                deploy.execute(deploy.configuration(a), a)

    def test_disabled_billing_stops_before_api_enablement_or_mutation(self):
        a = args()
        with patch.object(deploy, "cli", return_value="user@example.com") as cli, \
                patch.object(deploy, "get_json", side_effect=[{"name": "Prototype"}, {"billingEnabled": False}]):
            with self.assertRaisesRegex(RuntimeError, "Billing"):
                deploy.execute(deploy.configuration(a), a)
        self.assertEqual([unittest.mock.call("auth", "list", "--filter=status:ACTIVE", "--format=value(account)")], cli.call_args_list)

    def test_build_upload_excludes_secrets_caches_and_android(self):
        with tempfile.TemporaryDirectory() as source, tempfile.TemporaryDirectory() as target:
            root = Path(source)
            for name in ["backend/Dockerfile", "backend/src/main/App.java", "backend/.env",
                         "backend/build/output.jar", "backend/.gradle/cache", "backend/key.pem",
                         "database/migrations/V1__schema.sql", "android/credential.txt", ".env"]:
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("CANARY_SECRET" if name.endswith((".env", ".pem", "credential.txt")) else "source")
            with patch.object(deploy, "ROOT", root):
                deploy.prepare_build(Path(target), deploy.configuration(args()), "test")
            files = [p for p in Path(target).rglob("*") if p.is_file()]
            self.assertEqual({"Dockerfile", "App.java", "V1__schema.sql", "cloudbuild.json"}, {p.name for p in files})
            self.assertTrue(all("CANARY_SECRET" not in p.read_text() for p in files))
            config = json.loads((Path(target) / "cloudbuild.json").read_text())
            self.assertNotIn("secretEnv", json.dumps(config))

    def test_existing_secret_is_pinned_and_not_silently_rotated(self):
        a = args()
        factory = unittest.mock.Mock(side_effect=AssertionError("Never rotate an existing secret"))
        with patch.object(deploy, "get_json", side_effect=[{}, [{"name": "projects/123/secrets/scare-jwt-secret/versions/7"}]]), \
                patch.object(deploy, "cli") as cli:
            self.assertEqual(("scare-jwt-secret", "7"), deploy.ensure_secret(deploy.configuration(a), "jwt-secret", factory))
        factory.assert_not_called()
        self.assertEqual("add-iam-policy-binding", cli.call_args.args[1])

    def test_existing_database_user_never_resets_password(self):
        with patch.object(deploy, "get_json", return_value=[{"name": "scare_app"}]), \
                patch.object(deploy, "cli", side_effect=AssertionError("No secret access or password reset")):
            deploy.create_db_user(deploy.configuration(args()), ("scare-db-password", "1"))

    def test_secret_input_is_sent_to_stdin_and_not_cli_arguments(self):
        completed = unittest.mock.Mock(returncode=0, stdout=b"{}", stderr=b"")
        with patch.object(deploy.shutil, "which", return_value="gcloud"), \
                patch.object(deploy.subprocess, "run", return_value=completed) as run:
            deploy.cli("secrets", "versions", "add", "example", "--data-file=-", data=b"CANARY_SECRET")
        self.assertNotIn("CANARY_SECRET", str(run.call_args.args))
        self.assertEqual(b"CANARY_SECRET", run.call_args.kwargs["input"])


if __name__ == "__main__":
    unittest.main()
