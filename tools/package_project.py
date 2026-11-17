"""Package source only; omit caches, local databases, secrets, build output and original copies."""
from pathlib import Path
import hashlib
import json
import os
import zipfile

ROOT = Path(__file__).resolve().parents[1]
EXCLUDED = {".git", ".source-archives", ".build-tools", "dist", ".gradle", "build", ".idea", ".kotlin", "__pycache__"}


def main():
    output = ROOT / "dist"
    output.mkdir(exist_ok=True)
    files = []
    for current, directories, names in os.walk(ROOT):
        directories[:] = [name for name in directories if name not in EXCLUDED]
        for name in names:
            path = Path(current) / name
            if name in {"local.properties", ".env"} or name.startswith(".env.") and name != ".env.example":
                continue
            if path.suffix in {".log", ".pyc", ".key", ".pem", ".keystore", ".jks"}:
                continue
            files.append((path, path.relative_to(ROOT)))
    archive = output / "S-care-integrated.zip"
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as bundle:
        for path, relative in sorted(files):
            bundle.write(path, "S-care-integrated/" + relative.as_posix())
    with zipfile.ZipFile(archive) as bundle:
        assert bundle.testzip() is None
        names = set(bundle.namelist())
        assert "S-care-integrated/backend/gradle/wrapper/gradle-wrapper.jar" in names
        assert "S-care-integrated/android/app/src/main/assets/pose_landmarker_lite.task" in names
        assert not any("/.build-tools/" in n or n.endswith("/.env") for n in names)
    manifest = {"archive": archive.name, "sourceFiles": len(files),
        "sha256": hashlib.sha256(archive.read_bytes()).hexdigest(),
        "includesUserDatabase": False, "includesCredentials": False}
    (output / "source-package.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    print(json.dumps(manifest, indent=2))


if __name__ == "__main__":
    main()
