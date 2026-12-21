# Building Townsfolk Community Edition

[Documentation](../README.md) · [Русский](building.ru.md) · [Contributing](../../CONTRIBUTING.md)

**2.0.1 — The City Watch** targets Minecraft 1.21.1. Use JDK 21 and the checked-in [Gradle 9.2.1 wrapper](../../gradle/wrapper/gradle-wrapper.properties). [gradle.properties](../../gradle.properties) sets the mod version, Minecraft version and NeoForge 21.1.268. The [build script](../../build.gradle) defines the development runs and packaging tasks.

## Build from a checkout

Run commands in the repository root. In Windows PowerShell use `.\gradlew.bat` in place of `./gradlew`. On macOS with multiple JDKs, select Java 21 for this shell first.

```sh
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"
```

```sh
./gradlew --version
./gradlew build javadoc reviewSources --warning-mode all
```

Confirm that Gradle reports Java 21. The first run downloads plugins, dependencies and game assets. Later runs may use `--offline` once the cache contains all required files. The Java compiler treats source warnings as errors, excluding path, dependency class file and annotation processor diagnostics. Javadoc checks links and markup.

| Output | Location |
| --- | --- |
| Mod for client and server | `build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` |
| Review archive | `build/distributions/townsfolk-ce-2.0.1-review-sources.zip` |
| JUnit report | `build/reports/tests/test/index.html` |
| API documentation | `build/docs/javadoc/index.html` |

`build` runs JUnit and checks Java formatting. The [GameTest server and graphical clients](testing.md) run separately. Gradle’s `clean` deletes `build/`, including disposable worlds, screenshots, logs and local compatibility files. Keep originals and valuable saves elsewhere.

## Inspect the release files

The following shell commands use the JDK and `unzip`. They list the JAR, display its metadata and check the ZIP for damage.

```sh
jar tf build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar
unzip -p build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar META-INF/neoforge.mods.toml
unzip -tq build/distributions/townsfolk-ce-2.0.1-review-sources.zip
```

1. Check that the metadata shows `townsfolk`, `Townsfolk Community Edition`, `2.0.1` and Eli. Confirm that `META-INF/LICENSE` and `META-INF/NOTICE` are present. Check that no GameTest classes or original input JAR appear in the distribution.
2. Review the ZIP contents. `reviewSources` includes the source sets, assets, wrapper, documentation, development tools and GitHub templates through an allow-list. The wrapper JAR belongs in `gradle/wrapper/`. Look for accidentally included local files and missing source files.
3. Extract the ZIP into an empty directory, rerun the build and [tests](testing.md) there, and compare the two sets of archives with `shasum -a 256` or PowerShell’s `Get-FileHash`. Investigate differences before sharing.

Read [source provenance](provenance.md) before publication. Review the existing repository history separately from the source ZIP.

[Versioning](versioning.md) · [Compatibility](../reference/compatibility.md) · [Save migration](../migration/2.0.0.md)

## Website

The [Pages workflow](../../.github/workflows/pages.yml) builds the English and Russian sites from [website](../../website), the release metadata and the [generated player reference](../reference/professions.md). Python 3.9 or newer is sufficient. The site uses local fonts and game assets. A Java build is optional for the preview.

```sh
python3 -B tools/generate_reference.py --check
python3 -B -m unittest discover -s tools
python3 -B tools/build_site.py
python3 -m http.server 8000 --bind 127.0.0.1 --directory build/site
```

Open [the English preview](http://127.0.0.1:8000/) or [the Russian preview](http://127.0.0.1:8000/ru/). The generator recreates `build/site/` and checks local links, anchors, catalogs, language variants, previews and the sitemap. Edit the sources in `website/`. Keep the generated output out of Git.

Select **GitHub Actions** as the source in **Settings → Pages**. Pull requests check the site. A push to `main` or a manual run from `main` deploys the checked files. The [project site](https://dapadz.github.io/Townsfolk-Community-Edition/) uses the repository name as a URL prefix. After the first successful deployment, check the page before using its address in the GitHub About section.

The homepage download goes to the latest release. The installation guide links to the specific version from `gradle.properties`. When preparing a new release, verify the JAR and SHA-256 links after publishing the tag. Review the release story, comparison and counts in both languages.
