# Versioning and release names

[Player guides](../README.md) · [Русский](versioning.ru.md)

**Townsfolk Community Edition** uses the short name **Townsfolk CE** and repository name `townsfolk-community-edition`. The first CE release is **2.0.0 — The City Watch**. The previous internal sequence ends in the [development archive](../updates/archive/README.md).

| Change | Example | Rule |
| --- | --- | --- |
| Major | 3.0.0 | Breaking change to supported save data or public integration contracts. Document the migration and rollback path. |
| Minor | 2.1.0 | New, backward-compatible features. Give the update its own English and Russian title. |
| Patch | 2.0.1 | Compatible fixes and balance adjustments. Retain the current update title. |

Order prereleases as `2.1.0-alpha.1`, `2.1.0-beta.1`, `2.1.0-rc.1`, then `2.1.0`. These numbers illustrate the scheme. They do not announce future content.

## Release checklist

1. Set `mod_version` in [gradle.properties](../../gradle.properties). Set the Minecraft and NeoForge targets independently. Keep the mod ID and resource namespace `townsfolk` for saves, registries and data packs. Change the network protocol only when the wire format requires it.
2. Use tag `v2.0.0`, title **Townsfolk Community Edition 2.0.0 — The City Watch** and release page [2.0.0-the-city-watch](../updates/2.0.0-the-city-watch.md). Titles stay out of version strings. Languages use separate translation files.
3. Update both READMEs, changelogs, release notes, [migration](../migration/2.0.0.md) and reference tables. Document new features, expanded systems, fixes, balance changes, compatibility and known limitations.
4. [Build and verify](building.md). The mod file is `townsfolk-ce-2.0.0-mc1.21.1-neoforge.jar`. The source review archive is `townsfolk-ce-2.0.0-review-sources.zip`.

## Publishing with GitHub Actions

The [workflow](../../.github/workflows/build.yml) checks branch pushes, pull requests and manual runs from **Actions → Run workflow**. The build summary previews the release description. For `main` and manual runs, the `release-candidate` artifact contains the JAR, SHA-256 checksum, title and description for seven days. These runs do not publish a release.

### Preview a release

The [English](../../CHANGELOG.md) and [Russian](../../CHANGELOG.ru.md) changelogs each need exactly one section in the form `## 2.0.0 — Title` for the current version. The English heading supplies the release name. Both sections appear in the description, with documentation links pinned to the released commit.

After building, run these commands from the repository root with Python 3.9 or later. Look in `build/release/` for `title.txt`, `notes.md`, the JAR and its `.sha256` file.

```sh
python3 -B -m unittest discover -s tools
python3 -B tools/prepare_release.py --tag v2.0.0
```

### Publish a version

Review the [distribution terms](provenance.md), push the reviewed commit to `main` and wait for CI to pass. **Pushing a new version tag triggers publication** on GitHub Releases. This example assumes a configured `origin` and an up-to-date local `main` for version 2.0.0.

```sh
git tag -a v2.0.0 main -m "The City Watch"
git push origin refs/tags/v2.0.0
```

The tag must match `v<mod_version>` and point to a commit on `main`. The build, unit tests and server GameTests run again. Only the publishing job receives `contents: write`. It checks the tag and SHA-256, then attaches the JAR and checksum to the release. Versions ending in `-alpha.N`, `-beta.N` or `-rc.N` are marked as prereleases. To retry, use **Re-run jobs** on the original tag run. An existing release is left unchanged.
