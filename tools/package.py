"""Собирает два локальных архива по списку разрешённых путей."""
from hashlib import sha256
from pathlib import Path
import json
from zipfile import ZipFile, ZIP_DEFLATED

root = Path(__file__).resolve().parents[1]
dist = root / "dist"
devices = json.loads((root / "tools/devices.json").read_text(encoding="utf-8"))
documentation = [
    "README.md", "README.en.md", "docs/testing.md", "docs/testing.en.md", "docs/sync-07.png",
    "docs/screenshots/android-area.png", "docs/screenshots/android-preview.png",
    "docs/screenshots/watch-start.png", "docs/screenshots/watch-map.png",
]
sources = [
    ".gitattributes", ".gitignore", "LICENSE", *documentation, "samples", "tools",
    ".github/workflows/android.yml",
    "android/.gitignore", "android/app/src", "android/app/build.gradle.kts",
    "android/settings.gradle.kts", "android/gradle.properties",
    "android/gradle/wrapper", "android/gradlew", "android/gradlew.bat",
    "watch/manifest.xml", "watch/monkey.jungle", "watch/test.jungle",
    "watch/source", "watch/resources", "watch/tests", "watch/smoke",
]
install = ["dist/TrailBridge.apk", *["dist/TrailBridge.prg" if d == "venu3" else f"dist/TrailBridge-{d}.prg" for d in devices], "LICENSE", *documentation,
           "samples", "android/app/src/main/assets/credits.txt", "android/app/src/main/assets/licenses"]


def pack(entries, name):
    out = dist / f"TrailBridge-0.11.0-{name}.zip"
    with ZipFile(out, "w", compression=ZIP_DEFLATED) as z:
        for key in entries:
            path = root / key
            if key == "android/.gitignore" and not path.exists():
                continue
            assert path.exists(), key
            for file in sorted(path.rglob("*")) if path.is_dir() else [path]:
                if not file.is_file() or "__pycache__" in file.parts:
                    continue
                assert not file.is_symlink() and file.suffix.lower() not in {
                    ".pem", ".key", ".der", ".jks", ".p12", ".keystore", ".pyc", ".pbf", ".map", ".log"
                }
                archive = file.name if file.parent == dist else file.relative_to(root).as_posix()
                z.write(file, "TrailBridge/" + archive)
    with ZipFile(out) as z:
        assert z.testzip() is None
        print(out.name, len(z.namelist()), out.stat().st_size, sha256(out.read_bytes()).hexdigest())


if __name__ == "__main__":
    pack(sources, "source")
    pack(install, "test")
