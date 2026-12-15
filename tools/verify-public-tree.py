#!/usr/bin/env python3
"""Check the publishable source tree or Git index without displaying secret values."""
import argparse
import hashlib
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent
REQUIRED = {
    ".github/workflows/android.yml", ".github/workflows/public-audit.yml", ".gitignore",
    "settings.gradle.kts", "build.gradle.kts", "gradle.properties", "gradlew", "gradlew.bat",
    "gradle/wrapper/gradle-wrapper.properties", "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml", "app/src/main/cpp/CMakeLists.txt",
    "app/src/main/cpp/local_inference.cpp", "app/src/main/assets/llama.cpp-LICENSE.txt",
    "app/src/main/res/drawable/lacreme_mark.xml",
    "app/src/main/java/br/com/helena/MainActivity.kt",
    "app/src/test/java/br/com/helena/ImageVideoJobTest.kt", "tools/build-local-runtime.sh",
}
BINARIES = {
    "gradle/wrapper/gradle-wrapper.jar": "2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046",
    "app/src/localPreview/jniLibs/arm64-v8a/libhelena_local.so": "e1f2a720b244324a5451e4ac9c5fd0b08a8e30a59bc664d6a99fbace1323b7bd",
}
BLOCK_DIRS = {
    ".gradle", ".kotlin", ".idea", ".cxx", "build", "assinatura", "signing", "secrets", "node_modules",
}
BLOCK_EXTENSIONS = {
    ".apk", ".aab", ".apks", ".gguf", ".ggml", ".safetensors", ".p12", ".pfx", ".jks",
    ".keystore", ".gpg", ".pgp", ".pem", ".key", ".asc", ".kdbx", ".sqlite", ".sqlite3", ".db",
    ".log", ".zip", ".tar", ".gz", ".7z", ".db-wal", ".db-shm",
}
BLOCK_NAMES = {"local.properties", "keystore.properties", "signing.properties", "google-services.json"}
PATTERNS = (
    ("chave privada", r"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----"),
    ("credencial GitHub", r"\b(?:gh[pousr]_[a-zA-Z0-9]{30,}|github_pat_[a-zA-Z0-9_]{40,})"),
    ("credencial de API", r"\b(?:AIza[a-zA-Z0-9_-]{35}|sk-(?:or-v1-|ant-api\d+-|proj-)?[a-zA-Z0-9_\-]{20,}|xox[baprs]-[A-Za-z0-9-]{18,})"),
    ("credencial AWS", r"\b(?:AKIA|ASIA)[0-9A-Z]{16}\b"),
    ("JWT", r"\beyJ[a-zA-Z0-9_-]{8,}\.[a-zA-Z0-9_-]{8,}\.[a-zA-Z0-9_-]{12,}\b"),
    ("atribuição sensível", r"(?im)^\s*(?:export\s+)?(?:[A-Z0-9_]*(?:PASSWORD|SECRET|TOKEN|API_KEY))\s*=\s*['\x22][a-zA-Z0-9_+=/.-]{16,}['\x22]"),
)


def git(*args):
    return subprocess.check_output(["git", "-C", str(ROOT), *args])


def files(tracked):
    if tracked:
        for entry in git("ls-files", "--stage", "-z").split(b"\0"):
            if not entry:
                continue
            metadata, path = entry.split(b"\t", 1)
            mode, oid, stage = metadata.decode().split()
            name = path.decode()
            if mode not in {"100644", "100755"} or stage != "0":
                yield name, None
            else:
                yield name, git("cat-file", "blob", oid)
    else:
        for path in sorted(ROOT.rglob("*")):
            relative = path.relative_to(ROOT)
            if ".git" in relative.parts:
                continue
            if path.is_symlink():
                yield relative.as_posix(), None
            elif path.is_file():
                yield relative.as_posix(), path.read_bytes()


def violations(name, data):
    path = PurePosixPath(name.lower())
    stem = path.name
    if (
        set(path.parts[:-1]) & BLOCK_DIRS or path.suffix in BLOCK_EXTENSIONS or stem in BLOCK_NAMES
        or (stem.startswith(".env") and stem != ".env.example")
        or stem.startswith(("cookies", "sessions", "credentials", "lacreme-laboratorio"))
    ):
        yield "caminho bloqueado"
    if data is None:
        yield "link, submódulo ou entrada Git não resolvida"
        return
    if len(data) > 50 * 1024**2:
        yield "arquivo acima de 50 MiB; revise a estratégia de distribuição"
    if name in BINARIES:
        if hashlib.sha256(data).hexdigest() != BINARIES[name]:
            yield "SHA-256 diferente da base verificada"
        return
    try:
        content = data.decode("utf-8")
    except UnicodeDecodeError:
        yield "binário sem origem e checksum autorizados"
        return
    if "\0" in content:
        yield "binário sem origem e checksum autorizados"
        return
    for label, pattern in PATTERNS:
        for match in re.finditer(pattern, content):
            yield f"possível {label}, linha {content.count(chr(10), 0, match.start()) + 1}"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tracked", action="store_true", help="verifica os blobs preparados no índice Git")
    args = parser.parse_args()
    seen = set()
    issues = []
    for name, data in files(args.tracked):
        seen.add(name)
        issues.extend(f"{name}: {reason}" for reason in violations(name, data))
    issues.extend(f"{name}: arquivo indispensável ausente" for name in sorted((REQUIRED | BINARIES.keys()) - seen))
    if issues:
        print("\n".join(issues), file=sys.stderr)
        return 1
    print(f"{len(seen)} arquivos verificados; Gradle Wrapper e JNI ARM64 conferidos por SHA-256.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
