#!/usr/bin/env python3
"""Prepara e confere os anexos da release antes e depois dos testes nativos."""

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "build"))
import distribution as dist

ROOT, REPO = dist.ROOT, "sti-ufrn/integrador-je-cli"
URL = f"https://github.com/{REPO}"
RELEASES = f"repos/{REPO}/releases"


def output(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def api(endpoint, *args):
    return json.loads(output("gh", "api", "--hostname", "github.com", endpoint, *args))


def links(tag, base):
    url = f"{URL}/releases/download/{tag}/"

    def link(label, name):
        return f"[{label}]({url}{name}.zip) · [SHA-256]({url}{name}.zip.sha256)"

    rows = [link("ZIP universal (Java instalado)", base)]
    for key in dist.RUNTIMES["platforms"]:
        rows.append(link(key, f"{base}-{key}-jre25"))
    return "\n".join("- " + row for row in rows)


def check_commit(tag):
    sha = output("git", "rev-parse", "HEAD")
    if output("git", "status", "--porcelain", "-uall"):
        raise ValueError("Checkout da release possui alterações.")
    refs = {
        ref: commit
        for commit, ref in (
            line.split()
            for line in output(
                "git",
                "ls-remote",
                URL + ".git",
                "refs/heads/main",
                "refs/tags/" + tag,
                "refs/tags/" + tag + "^{}",
            ).splitlines()
        )
    }
    if (
        refs.get("refs/heads/main") != sha
        or refs.get("refs/tags/" + tag + "^{}", refs.get("refs/tags/" + tag)) != sha
    ):
        raise ValueError("A tag, main e o checkout devem apontar para o mesmo commit.")
    return sha


def draft(tag, sha):
    pages = api(RELEASES + "?per_page=100", "--paginate", "--slurp")
    for r in (r for page in pages for r in page if r["tag_name"] == tag):
        if not r["draft"] or r["prerelease"] or r["target_commitish"] != sha:
            raise ValueError("A release existente não é o rascunho deste commit.")
        return r
    return None


def assets(release):
    result = {}
    for a in release["assets"]:
        digest = a.get("digest") or ""
        if a["state"] != "uploaded" or not re.fullmatch("sha256:[a-f0-9]{64}", digest):
            raise ValueError(f"Anexo incompleto: {a['name']}")
        result[a["name"]] = digest[7:]
    return result


def names():
    archives = [dist.BASE + ".zip", *(f"{dist.BASE}-{k}-jre25.zip" for k in dist.RUNTIMES["platforms"])]
    return {"bom.json", *archives, *(a + ".sha256" for a in archives)}


def release_notes(links, sha, base_digest):
    return f"{links}\n\nCommit `{sha}` · SHA-256 do ZIP universal `{base_digest}`"


def stage(tag, sha, release, notes):
    base = dist.OUT / (dist.BASE + ".zip")
    remote = assets(release) if release else {}
    if remote and base.name not in remote:
        raise ValueError("Rascunho sem o pacote base aprovado.")
    approved = remote.get(base.name) or dist.digest(base)
    prefix = release_notes(notes, sha, "")
    notes = release_notes(notes, sha, approved)
    if release and not remote and release["body"].strip() != notes:
        # O runner pode cair entre a criação do rascunho e o primeiro upload.
        # Só um rascunho vazio, reconhecido pelo commit e pelo formato, aceita novo ensaio.
        old = re.escape(prefix).replace("``", "`[a-f0-9]{64}`")
        if not re.fullmatch(old, release["body"].strip()):
            raise ValueError("Notas inesperadas no rascunho vazio.")
        output("gh", "release", "edit", tag, "--repo", REPO, "--notes", notes)
        release = draft(tag, sha)
    if not release:
        output(
            "gh",
            "release",
            "create",
            tag,
            "--repo",
            REPO,
            "--verify-tag",
            "--draft",
            "--target",
            sha,
            "--title",
            f"Integrador JE CLI {tag}",
            "--notes",
            notes,
        )
        release = draft(tag, sha)
    remote = assets(release)
    if remote.keys() - names() or release["body"].strip() != notes:
        raise ValueError("Checksum ou notas divergentes no rascunho.")

    if base.name in remote:
        # O ZIP base guarda juntos o JAR aprovado e seu SBOM, inclusive após perda do runner.
        with tempfile.TemporaryDirectory() as tmp:
            output(
                "gh", "release", "download", tag, "--repo", REPO, "--pattern", base.name, "--dir", tmp
            )
            restored = Path(tmp) / base.name
            if dist.digest(restored) != remote[base.name]:
                raise ValueError("Checksum divergente no pacote recuperado.")
            shutil.copyfile(restored, base)
    with zipfile.ZipFile(base) as z:
        bom = z.read(dist.APP + "/bom.json")
    (dist.OUT / "bom.json").write_bytes(bom)
    (dist.OUT / (base.name + ".sha256")).write_bytes(f"{dist.digest(base)}  {base.name}\n".encode())
    for platform in dist.RUNTIMES["platforms"]:
        subprocess.run(
            [sys.executable, str(ROOT / "scripts/build/distribution.py"), platform], check=True
        )
    expected = {n: dist.digest(dist.OUT / n) for n in names()}
    if any(expected[n] != h for n, h in remote.items()):
        raise ValueError("SHA-256 divergente no rascunho.")
    for name in sorted(names() - remote.keys(), key=lambda n: (n != base.name, n)):
        output("gh", "release", "upload", tag, str(dist.OUT / name), "--repo", REPO)
    if assets(draft(tag, sha)) != expected:
        raise ValueError("Anexos divergentes após upload.")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("digests=" + json.dumps(expected, sort_keys=True, separators=(",", ":")), file=out)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["prepare", "check", "stage", "finish"])
    parser.add_argument("tag")
    argv = sys.argv[1:]
    if argv == ["--prepare"]:
        argv = ["prepare", "v" + dist.VERSION]
    args = parser.parse_args(argv)
    tag = args.tag
    if tag != "v" + dist.VERSION or not re.fullmatch(r"v(0|[1-9]\d*)(\.(0|[1-9]\d*)){2}", tag):
        raise ValueError("A tag exige a mesma versão estável do POM.")
    notes = links(tag, dist.BASE)
    path = ROOT / "README.md"
    text = path.read_text(encoding="utf-8")
    start, end = "<!-- release:start -->", "<!-- release:end -->"
    prefix, rest = text.split(start)
    _, suffix = rest.split(end)
    updated = prefix + start + "\n" + notes + "\n" + end + suffix
    if args.action == "prepare":
        path.write_text(updated, encoding="utf-8")
        return
    if text != updated:
        raise ValueError("Prepare os links de download antes do fechamento.")
    if ET.parse(ROOT / "pom.xml").findtext("{*}scm/{*}url") != URL:
        raise ValueError("O repositório do POM deve corresponder ao da STI.")
    sha = check_commit(tag)
    if args.action == "check":
        return
    release = draft(tag, sha)
    if args.action == "stage":
        stage(tag, sha, release, notes)
    else:
        expected = json.loads(os.environ["APPROVED_DIGESTS"])
        if (
            set(expected) != names()
            or not release
            or assets(release) != expected
            or release["body"].strip() != release_notes(notes, sha, expected[dist.BASE + ".zip"])
        ):
            raise ValueError("Os anexos do rascunho diferem dos testados.")
        result = api(f"{RELEASES}/{release['id']}", "--method", "PATCH", "-F", "draft=false")
        if result["draft"] or result["tag_name"] != tag:
            raise ValueError("Publicação não confirmada.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
