# Contributing to Townsfolk Community Edition

[Documentation](docs/README.md) · [Русский](CONTRIBUTING.ru.md) · [Architecture](docs/development/architecture.md) · [Versioning](docs/development/versioning.md)

Eli created the original Townsfolk mod. Read [source provenance](docs/development/provenance.md), [LICENSE](LICENSE) and [NOTICE](NOTICE) before working with recovered code or artwork. Include the origin and relevant permissions for any third-party material you contribute.

## Work on a change

1. Follow the [build guide](docs/development/building.md) for JDK 21 and the checked-in wrapper. Reproduce the issue in a disposable world. Record the district, time, simulation distance, stock, staff and relevant policies.
2. Keep rules in the feature package that owns the state. If you add a setting, update persistence, the server action, the book snapshot and both locales together.
3. Add a JUnit test for deterministic rules or a NeoForge GameTest for behaviour that needs a world. Include failure and reload cases when changing inventory, money or saved state.
4. Format Java with `./gradlew spotlessApply`. Keep unrelated formatting changes separate. Run the [relevant checks](docs/development/testing.md) and follow the [asset guidelines](docs/development/asset-guidelines.md) for visual changes.
5. Explain the visible result, save compatibility and test conditions in your change description. Include screenshots for book layout changes. Redact personal data from logs and screenshots.

## Preserve compatibility

Use English Javadoc for public contracts. Describe units, execution side, ownership, failure conditions and state transitions where they matter. In particular, distinguish a price quote, a reservation of funds and a completed transfer of money and items. Choose names that express what each value represents.

Keep the mod ID, existing translation identifiers, saved keys and registry names stable. Coordinate network changes with `ModNetwork`. Check English and Russian at different GUI scales. Keep development worlds, runtime logs and generated JARs outside the sources.

[Compatible mods](docs/reference/compatibility.md) · [Migrating saves to 2.0.0](docs/migration/2.0.0.md)
