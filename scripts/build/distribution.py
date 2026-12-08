"""Empacota o JAR aprovado e os runtimes fixados da distribuição."""

import argparse
import hashlib
import json
import os
import shutil
import stat
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = "integrador-je-cli"
OUT = ROOT / "target"
VERSION = ET.parse(ROOT / "pom.xml").findtext("{*}version")
BASE = f"{APP}-{VERSION}"
RUNTIMES = json.loads((ROOT / "config/temurin-25.json").read_text())
PUBLIC = (
    "integrador-je",
    "integrador-je.cmd",
    ".env.example",
    "queries/sigaa/students.sql",
    "queries/sigaa/enrollments.sql",
    "LICENSE",
    "THIRD_PARTY_NOTICES.md",
    "docs/business.md",
    "docs/data-dictionary.md",
    "docs/submission-and-reconciliation.md",
    "licenses/APACHE-2.0.txt",
    "licenses/LGPL-2.1.txt",
    "licenses/POSTGRESQL-JDBC.txt",
    "licenses/maven-wrapper-NOTICE.txt",
)


def digest(path):
    with path.open("rb") as stream:
        h = hashlib.sha256()
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
        return h.hexdigest()


def put(z, name, data, mode=0o644):
    info = zipfile.ZipInfo(f"{APP}/{name}")
    info.create_system = 3
    info.external_attr = (mode | (stat.S_IFDIR if name.endswith("/") else stat.S_IFREG)) << 16
    info.compress_type = zipfile.ZIP_DEFLATED
    z.writestr(info, data)


def portable(archive, sbom):
    with zipfile.ZipFile(archive, "w") as z:
        for name in PUBLIC:
            path = ROOT / name
            if path.is_symlink():
                raise ValueError(f"Arquivo público simbólico: {name}")
            data = path.read_bytes()
            if name.endswith(".cmd"):
                data = data.replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")
            put(z, name, data, 0o755 if name == "integrador-je" else 0o644)
        put(z, "README.md", (ROOT / "USAGE.md").read_bytes())
        put(z, APP + ".jar", (ROOT / APP / "target" / (BASE + ".jar")).read_bytes())
        if sbom:
            put(z, "bom.json", (OUT / "bom.json").read_bytes())


def distribution(archive, platform, cache, tmp):
    spec = RUNTIMES["platforms"][platform]
    source = cache / spec["url"].rsplit("/", 1)[1]
    if not source.is_file():
        subprocess.run(
            [
                "curl",
                "-qfLsS",
                "--retry",
                "3",
                "--max-time",
                "300",
                "-o",
                str(tmp / "download"),
                spec["url"],
            ],
            check=True,
        )
        if digest(tmp / "download") != spec["sha256"]:
            raise ValueError("SHA-256 inesperado no download do Temurin.")
        shutil.move(str(tmp / "download"), source)
    if digest(source) != spec["sha256"]:
        raise ValueError(f"Checksum inválido: {source.name}")
    unpacked = tmp / "runtime"
    unpacked.mkdir()
    if source.suffix == ".zip":
        with zipfile.ZipFile(source) as z:
            z.extractall(unpacked)
    else:
        subprocess.run(["tar", "-xzf", str(source), "-C", str(unpacked)], check=True)
    (runtime,) = unpacked.iterdir()
    portable_zip = OUT / (BASE + ".zip")
    expected = (OUT / (BASE + ".zip.sha256")).read_text().split()
    if expected != [digest(portable_zip), portable_zip.name]:
        raise ValueError("O ZIP base não confere com o checksum.")
    shutil.copyfile(portable_zip, archive)
    with zipfile.ZipFile(archive, "a") as z:
        put(
            z,
            "temurin.json",
            json.dumps(
                {"release": RUNTIMES["release"], "source": RUNTIMES["source"], **spec}, indent=2
            ).encode()
            + b"\n",
        )
        for path in sorted(runtime.rglob("*")):
            if not path.resolve().is_relative_to(runtime.resolve()):
                raise ValueError(f"Link fora da JRE: {path.name}")
            if path.is_file():
                mode = 0o755 if path.stat().st_mode & 0o111 else 0o644
                put(z, "jre-25/" + path.relative_to(runtime).as_posix(), path.read_bytes(), mode)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("platform", choices=["portable", *RUNTIMES["platforms"]])
    parser.add_argument("--cache", type=Path)
    parser.add_argument("--output", type=Path, default=OUT)
    parser.add_argument("--sbom", action="store_true", help="incluir o SBOM do build de release")
    args = parser.parse_args()
    name = BASE if args.platform == "portable" else f"{BASE}-{args.platform}-jre25"
    args.output.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=args.output) as work:
        tmp = Path(work)
        archive = tmp / (name + ".zip")
        if args.platform == "portable":
            portable(archive, args.sbom)
        else:
            cache = args.cache or tmp
            cache.mkdir(exist_ok=True, parents=True)
            distribution(archive, args.platform, cache, tmp)
        checksum = tmp / (name + ".zip.sha256")
        checksum.write_bytes(f"{digest(archive)}  {archive.name}\n".encode())
        os.replace(archive, args.output / archive.name)
        os.replace(checksum, args.output / checksum.name)
        print(args.output / archive.name)


if __name__ == "__main__":
    main()
