#!/usr/bin/env python3
"""Stage a tested mod JAR, its checksum and bilingual GitHub release notes."""

import argparse
import hashlib
import os
import re
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
NUMBER = r"(?:0|[1-9][0-9]*)"
VERSION = re.compile(rf"{NUMBER}\.{NUMBER}\.{NUMBER}(?:-(?:alpha|beta|rc)\.[1-9][0-9]*)?")


def changelog_entry(path: Path, version: str, link_base: str) -> tuple[str, str]:
    """Select one named version and resolve repository links outside the changelog."""
    sections = re.split(r"^##[ \t]+", path.read_text(encoding="utf-8"), flags=re.M)
    prefix = f"{version} — "
    entries = [section for section in sections[1:] if section.startswith(prefix)]
    if len(entries) != 1:
        raise ValueError(f"{path.name} must have exactly one '## {prefix}<title>' section")
    heading, _, body = entries[0].partition("\n")
    title = heading[len(prefix):].strip()
    if not title or not body.strip():
        raise ValueError(f"Missing release title or notes for {version} in {path.name}")
    body = re.sub(r"\]\((?![a-zA-Z][\w+.-]*:|/|#)", lambda _: f"]({link_base}", body.strip())
    return title, body


def prepare(root: Path, tag: str, link_base: str) -> Path:
    properties = dict(
        line.split("=", 1)
        for line in (root / "gradle.properties").read_text(encoding="utf-8").splitlines()
        if line.startswith(("mod_version=", "minecraft_version=", "neo_version="))
    )
    version = properties["mod_version"]
    minecraft = properties["minecraft_version"]
    neoforge = properties["neo_version"]
    if not VERSION.fullmatch(version):
        raise ValueError(f"Unsupported mod_version: {version}")
    if tag and tag != f"v{version}":
        raise ValueError(f"Tag {tag} does not match mod_version. Expected v{version}.")

    title, english = changelog_entry(root / "CHANGELOG.md", version, link_base)
    russian_title, russian = changelog_entry(root / "CHANGELOG.ru.md", version, link_base)
    filename = f"townsfolk-ce-{version}-mc{minecraft}-neoforge.jar"
    jar = root / "build" / "libs" / filename
    checksum = hashlib.sha256(jar.read_bytes()).hexdigest()
    notes = f"""**Minecraft Java {minecraft}** · **NeoForge {neoforge}** · **Java 21**

## {title}

{english}

**Installation.** Back up the world. Replace earlier Townsfolk JARs with `{filename}` in the `mods` folder on each client and the server.

Community Edition is an unofficial continuation of [Eli’s Townsfolk]({link_base}docs/development/provenance.md).

---

## {russian_title}

{russian}

**Установка.** Сделайте резервную копию мира. Замените прежние JAR-файлы Townsfolk на `{filename}` в папке `mods` на сервере и у каждого игрока.

Community Edition — неофициальное продолжение [оригинального мода Townsfolk от Eli]({link_base}docs/development/provenance.ru.md).
"""
    output = root / "build" / "release"
    output.mkdir(parents=True, exist_ok=True)
    # Local previews may reuse the staging directory across versions.
    for previous in output.glob("townsfolk-ce-*-neoforge.jar*"):
        if previous.name.endswith((".jar", ".jar.sha256")):
            previous.unlink()
    shutil.copyfile(jar, output / filename)
    (output / f"{filename}.sha256").write_text(f"{checksum}  {filename}\n", encoding="utf-8")
    (output / "title.txt").write_text(f"Townsfolk Community Edition {version} — {title}\n", encoding="utf-8")
    (output / "notes.md").write_text(notes, encoding="utf-8")
    return output


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", default="", help="require the given release tag to match gradle.properties")
    args = parser.parse_args()
    base = "../../"
    if os.environ.get("GITHUB_ACTIONS") == "true":
        base = "{GITHUB_SERVER_URL}/{GITHUB_REPOSITORY}/blob/{GITHUB_SHA}/".format_map(os.environ)
    try:
        output = prepare(ROOT, args.tag, base)
    except (OSError, KeyError, ValueError) as error:
        parser.error(str(error))
    print(f"Prepared {output}")


if __name__ == "__main__":
    main()
