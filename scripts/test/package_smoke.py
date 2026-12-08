"""Executa o pacote extraído com consultas fictícias e um PostgreSQL em loopback."""

import argparse
import json
import os
import shutil
import socket
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from contextlib import contextmanager
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SQL = ROOT / "integrador-je-cli/src/test/resources/sql"
WINDOWS = os.name == "nt"


@contextmanager
def database(tmp, provided_port):
    if provided_port:
        yield provided_port, "fixture"
        return
    # Nos runners nativos, cada job cria seu próprio cluster descartável.
    pgdir = os.environ.get("PG_BIN")
    if not pgdir:
        pgdir = subprocess.check_output(["pg_config", "--bindir"], text=True).strip()
    data = tmp / "pgdata"
    pgctl = str(Path(pgdir) / "pg_ctl")
    password = tmp / "db-password"
    password.write_text("fixture\n")
    subprocess.run(
        [
            str(Path(pgdir) / "initdb"),
            "-D",
            data,
            "-U",
            "fixture",
            "-A",
            "scram-sha-256",
            "--pwfile",
            password,
            "--encoding=UTF8",
            "--no-locale",
        ],
        check=True,
    )
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    options = f"-h 127.0.0.1 -p {port}"
    if not WINDOWS:
        options += " -c unix_socket_directories=''"
    subprocess.run(
        [pgctl, "-D", data, "-l", tmp / "postgres.log", "-o", options, "-w", "start"], check=True
    )
    try:
        yield port, "postgres"
    finally:
        subprocess.run([pgctl, "-D", data, "-m", "fast", "-w", "stop"], check=True)


def exercise(archive, tmp, port, dbname):
    dest = tmp / "pasta com espaços" / archive.stem
    with zipfile.ZipFile(archive) as bundle:
        for item in bundle.infolist():
            path = Path(bundle.extract(item, dest))
            if not WINDOWS and item.external_attr >> 16 and path.is_file():
                path.chmod(item.external_attr >> 16 & 0o777)
    app = dest / "integrador-je-cli"
    wrapper = app / ("integrador-je.cmd" if WINDOWS else "integrador-je")
    env = {k: v for k, v in os.environ.items() if not k.startswith(("JE_", "SOURCE_", "SPRING_", "GH_"))}
    if (app / "jre-25").exists():
        # Um JAVA_HOME inválido e um PATH sem Java provam a seleção do runtime embarcado.
        env["JAVA_HOME"] = str(tmp / "java-ausente")
        env["PATH"] = str(Path(os.environ["SystemRoot"]) / "System32") if WINDOWS else "/usr/bin:/bin"
        env["JDK_JAVA_OPTIONS"] = "-XshowSettings:properties"

    def cli(*args):
        proc = subprocess.run(
            [str(wrapper), *args],
            cwd=tmp,
            env=env,
            capture_output=True,
            check=False,
            encoding="utf-8",
            errors="replace",
            timeout=90,
        )
        if proc.returncode:
            raise ValueError(f"{args}: {proc.returncode}\n{proc.stderr}\n{proc.stdout}")
        if "JDK_JAVA_OPTIONS" in env:
            home = next(
                line.split("=", 1)[1].strip()
                for line in proc.stderr.splitlines()
                if line.strip().startswith("java.home =")
            )
            # A JVM pode escrever propriedades no encoding da plataforma.
            if "jre-25" not in Path(home).parts:
                raise ValueError("O wrapper não usou o Java embarcado.")
        return proc.stdout

    version = ET.parse(ROOT / "pom.xml").findtext("{*}version")
    assert cli("--version").strip() == f"Integrador JE CLI {version}"
    assert "run --dry-run" in cli("--help")
    for kind in ("students", "enrollments"):
        shipped = Path("queries", "sigaa", f"{kind}.sql")
        assert (app / shipped).read_bytes() == (ROOT / shipped).read_bytes()
        shutil.copyfile(SQL / f"{kind}-mec.sql", tmp / f"{kind}.sql")
    (app / ".env").write_text(
        "JE_INSTITUTION=teste\n"
        f"SOURCE_JDBC_URL=jdbc:postgresql://127.0.0.1:{port}/{dbname}\n"
        "SOURCE_USERNAME=fixture\nSOURCE_PASSWORD=fixture\n"
        f"SOURCE_STUDENTS_QUERY={tmp / 'students.sql'}\n"
        f"SOURCE_ENROLLMENTS_QUERY={tmp / 'enrollments.sql'}\n",
        encoding="utf-8",
    )
    cli("validate")
    run = json.loads(cli("run", "--dry-run", "--format", "json"))
    report = json.loads(cli("report", "--run-id", run["runId"], "--format", "json"))
    assert run["identity"]["target"] == ""
    assert report["runId"] == run["runId"] and report["exitCode"] == 0
    assert len(report["counts"]) == 2 and all(
        c["read"] == 1 and c["attempts"] == 0 and c["rejectedLocal"] == 0
        for c in report["counts"].values()
    )
    assert list((app / ".state").rglob("pending.csv"))
    print(f"{archive.name}: versão, ajuda, configuração, simulação e relatório aprovados.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+")
    parser.add_argument("--fixture-port", type=int)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as work, database(Path(work), args.fixture_port) as db:
        for archive in args.archives:
            exercise(archive, Path(work), *db)
