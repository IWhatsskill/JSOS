#!/usr/bin/env python3
"""Export the buildable public JSOS modules into a new directory outside the checkout."""
import argparse
import hashlib
from pathlib import Path
import re
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
MODULES = {
    "app/phone", "app/hud", "app/watch", "core/protocol", "core/hud-document", "core/openclaw",
    "transport/rokid", "transport/rokid-hud", "transport/wear", "extension/phone", "extension/hud",
    "design/phone", "design/hud", "design/watch", "design/fonts", "design/icons", "design/localization",
}
FILES = {
    ".editorconfig", ".gitattributes", ".gitignore", "README.md", "LICENSE", "COPYRIGHT",
    "gradlew", "gradlew.bat", "gradle.properties", "build.gradle.kts", "settings.gradle.kts", "lint.xml",
    "gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
    "build-logic/build.gradle.kts", "build-logic/settings.gradle.kts",
    "docs/BETA_3.md", "docs/GETTING_STARTED.md", "docs/SHOWCASE.md",
    "docs/images/v2-agent-session-banner.png",
    "docs/images/v2-agents.webp",
    "docs/images/v2-approval.webp",
    "docs/images/v2-ask-user.webp",
    "docs/images/v2-clear.webp",
    "docs/images/v2-core-appearances.webp",
    "docs/images/v2-core.webp",
    "docs/images/v2-hero-ask-user.png",
    "docs/images/v2-hero.webp",
    "docs/images/v2-hud-agent-chats.webp",
    "docs/images/v2-hud-agent-sessions.webp",
    "docs/images/v2-hud-layout-presets.webp",
    "docs/images/v2-hud-positions.webp",
    "docs/images/v2-hud-settings.webp",
    "docs/images/v2-hud-views.webp",
    "docs/images/v2-hud-workflow.webp",
    "docs/images/v2-hud.webp",
    "docs/images/v2-tool-activity.png",
    "docs/images/v2-image-reply.png",
    "docs/images/v2-image-open.png",
    "docs/images/v2-watch.webp",
    "docs/videos/jsos-v2-demo.mp4",
    "docs/ERSTSTART.md", "docs/ROKID.md", "tools/env.sh", "tools/public-source.py",
    "design/fonts/OFL-IBM-Plex.txt", "design/fonts/OFL-JetBrains-Mono.txt", "design/phone/licenses/Manrope.txt",
}
SENSITIVE = re.compile(rb"-----BEGIN (?:[A-Z]+ )*PRIVATE KEY-----|\bgh[pousr]_[A-Za-z0-9]{28,}\b|\bsk-(?:proj-)?[A-Za-z0-9_-]{30,}\b")


def included(path):
    name = path.as_posix()
    if name in FILES:
        return True
    if name.startswith("build-logic/src/main/kotlin/"):
        return path.suffix in {".kt", ".kts"}
    if len(path.parts) < 3 or "/".join(path.parts[:2]) not in MODULES:
        return False
    if len(path.parts) == 3:
        return path.name in {"build.gradle.kts", "proguard-rules.pro"}
    if path.parts[2] != "src":
        return False
    if path.suffix in {".kt", ".java", ".xml"}:
        return True
    if path.suffix == ".png":
        return path.parts[3] == "test" and "roborazzi" in path.parts
    if path.suffix == ".ttf":
        return name.startswith(("design/fonts/src/main/res/font/", "design/phone/src/main/res/font/"))
    if path.name == "robolectric.properties":
        return path.parts[3:-1] == ("test", "resources")
    return name == "extension/phone/src/test/resources/META-INF/services/com.jsos.extension.phone.CoreExtension"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--include-untracked", action="store_true", help="include allowed, non-ignored sources when testing an uncommitted candidate")
    args = parser.parse_args()
    target = args.destination.resolve()
    if target.exists() or target.is_relative_to(ROOT):
        parser.error("Choose a new directory outside the source checkout.")
    flags = ["--cached", "--others", "--exclude-standard"] if args.include_untracked else ["--cached"]
    raw = subprocess.check_output(["git", "-C", str(ROOT), "ls-files", *flags, "-z"])
    paths = sorted({Path(item.decode("utf-8")) for item in raw.split(b"\0") if item})
    selected = []
    digest = hashlib.sha256()
    for path in paths:
        if not included(path):
            continue
        src = ROOT / path
        if not src.exists():  # a tracked deletion is absent from the current working source
            continue
        if src.is_symlink() or src.resolve() != src or not src.is_file():
            raise SystemExit(f"Unexpected source type: {path}")
        data = src.read_bytes()
        if SENSITIVE.search(data):
            raise SystemExit(f"Credential marker in {path}; review source.")
        digest.update(path.as_posix().encode() + b"\0" + hashlib.sha256(data).digest())
        selected.append((src, path, data))
    missing = FILES - {path.as_posix() for _, path, _ in selected}
    if missing:
        raise SystemExit("Required files missing: " + ", ".join(sorted(missing)))
    target.mkdir(parents=True)
    for src, path, data in selected:
        dest = target / path
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)
        shutil.copymode(src, dest)
    print(f"{len(selected)} files, source SHA-256 {digest.hexdigest()}")


if __name__ == "__main__":
    main()

