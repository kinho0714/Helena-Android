#!/usr/bin/env python3
"""Export the Markdown index and documents from an authorized, debuggable laCreme 0.6.6."""
import argparse
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path
from uuid import UUID
from xml.etree import ElementTree
from zipfile import ZIP_DEFLATED, ZipFile

PACKAGE = "br.com.helena.mobile.preview"
MAX_DOCUMENT_BYTES = 512 * 1024


def read_app_file(adb, path, limit):
    result = subprocess.run(
        [adb, "exec-out", "run-as", PACKAGE, "cat", path],
        check=True, capture_output=True, timeout=30,
    )
    if len(result.stdout) > limit:
        raise ValueError("Um arquivo ultrapassa o limite do backup.")
    return result.stdout


def export(adb, output):
    xml = read_app_file(adb, "shared_prefs/helena_projects.xml", 128 * 1024)
    index = ElementTree.fromstring(xml).find("./string[@name='items']")
    projects = json.loads((index.text or "[]") if index is not None else "[]")
    if not isinstance(projects, list) or not projects or len(projects) > 30:
        raise ValueError("Não encontrei uma lista válida de projetos para exportar.")
    used = set()
    manifest = {"format": "lacreme-portable", "version": 1, "projects": [], "tabs": []}
    temporary = output.with_name(output.name + f".part-{os.getpid()}")
    try:
        with ZipFile(temporary, "x", ZIP_DEFLATED) as archive:
            temporary.chmod(0o600)
            for project in projects:
                document_id = project["id"]
                title = project["title"]
                if str(UUID(document_id)) != document_id or document_id in used:
                    raise ValueError("Identificador de projeto inválido ou repetido.")
                if not isinstance(title, str) or not title.strip() or len(title) > 110 or any(ord(c) < 32 or 127 <= ord(c) <= 159 for c in title):
                    raise ValueError("Título de projeto inválido.")
                used.add(document_id)
                manifest["projects"].append({"id": document_id, "title": title})
            archive.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False))
            for entry in manifest["projects"]:
                document_id = entry["id"]
                data = read_app_file(adb, f"files/project-documents/{document_id}.md", MAX_DOCUMENT_BYTES)
                text = data.decode("utf-8-sig")
                if not text.strip() or "\x00" in text:
                    raise ValueError("O Markdown de um projeto é inválido.")
                archive.writestr(f"documents/{document_id}.md", data)
        # Exclusive creation also works on shared storage without hard-link support.
        with temporary.open("rb") as source, output.open("xb") as destination:
            try:
                shutil.copyfileobj(source, destination)
                destination.flush()
            except OSError:
                output.unlink(missing_ok=True)
                raise
    finally:
        temporary.unlink(missing_ok=True)
    return len(manifest["projects"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("saida", type=Path, help="novo arquivo .zip")
    parser.add_argument("--adb", default="adb", help="caminho para adb")
    args = parser.parse_args()
    if args.saida.exists():
        parser.error("Escolha um arquivo de saída que ainda não existe.")
    try:
        total = export(args.adb, args.saida)
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError, ElementTree.ParseError) as failure:
        print(f"Backup não criado: {failure}. Confira o ADB e a instalação 0.6.6 antes de desinstalar.", file=sys.stderr)
        return 1
    print(f"{total} projeto(s) em {args.saida}. Mantenha uma cópia privada.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
