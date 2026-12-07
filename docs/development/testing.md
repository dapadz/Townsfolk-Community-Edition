# Testing Townsfolk Community Edition

[Documentation](../README.md) · [Русский](testing.ru.md) · [Contributing](../../CONTRIBUTING.md)

Follow the [build instructions](building.md) for JDK 21 and the wrapper. Run commands from the repository root. [Continuous integration](../../.github/workflows/build.yml) uses separate jobs for packaging with unit tests and the dedicated GameTest server.

## Rules and resources

Use [JUnit](../../src/test/java/com/eli/townsfolk) for state transitions, budgets, packet limits and resource checks. The first example runs only the patrol editor and packet codec tests. Run the full suite before sharing a change.

```sh
./gradlew test --tests '*PatrolDraftTest' --tests '*PatrolEditCodecTest'
./gradlew spotlessCheck test
python3 tools/generate_reference.py --check
```

- Read `build/reports/tests/test/index.html` for JUnit failures. Coverage includes translations, models, local Markdown links and screenshot references.
- `spotlessApply` rewrites all Java source sets using Google Java Format in AOSP style. Review the diff and separate unrelated formatting changes.
- The [reference generator](../../tools/generate_reference.py) uses Python 3.9 or newer. The separate `--check` command compares both languages without writing files. After changing game data, review the examples, regenerate without the flag and check the resulting pages.

## Server scenarios

[GameTest](../../src/gameTest/java/com/eli/townsfolk) exercises loaded worlds, pathfinding, inventory transfers and interruptions. Its scenarios and UI verification clients are excluded from the mod JAR.

```sh
./gradlew runGameTestServer
```

Look for failed scenarios and the final summary in `build/gametest-run/logs/latest.log`. Include the failing scenario name and the first relevant exception when reporting a failure.

| Task | When to use it |
| --- | --- |
| `./gradlew runGameTestServer -PloadOnly` | Isolate the [crowded village scenarios](../../src/gameTest/java/com/eli/townsfolk/gametest/VillageLoadGameTests.java) for repeatable comparisons. Use the same settings on both revisions. |
| `./gradlew runGameTestServer -PwithCompatMods` | Place [compatible mods and their required libraries](../reference/compatibility.md) in `build/compat-run/mods/` first. Verify the loaded mod list in `build/compat-run/logs/latest.log`. The flag selects an isolated directory and installs nothing. |

Keep working copies of mods and test saves outside `build/`. Gradle’s `clean` deletes both run directories.

## Automated interface checks

Use a graphical desktop and run one client at a time. Each uses its own world, logs and screenshots. Inspect `logs/latest.log` inside the listed directory. Some clients record several milestones, so confirm the intended scenario completed and look for later failures.

```sh
./gradlew runWatchUiClient
./gradlew runSurveyUiClient
./gradlew runResidentUiClient
```

| Client | Coverage | Directory and log marker |
| --- | --- | --- |
| `runWatchUiClient` | All seven Safety sections, validation, discard and save, live path and plan, guard orders, budget and tariffs | `build/watch-ui-run` · `WATCH_UI_PASS` |
| `runSurveyUiClient` | Building selection, floor plans, gates, undo, saving and reopening a survey | `build/survey-ui-run` · `SURVEY_UI_PASS` |
| `runResidentUiClient` | Resident dossiers, housing, family tree, routes, calendar and all ten ledger tabs | `build/resident-ui-run` · `RESIDENT_UI_PASS` |

## Manual checks for The City Watch

Run `./gradlew runClient` and use a temporary world. Check the ledger in English and Russian at two GUI scales, including a compact layout.

1. Assign a guard a route beside a two-storey home. Compare the checked plan and active path during a shift. Block a street, then trigger combat and observe the return to patrol.
2. Empty the armoury and inspect the reported shortage. Save during a defence order and reload. Check the supplier, price, progress and stock. Confirm a single payment at handover.
3. Try the same settings as a manager and a read-only visitor. A rejected edit must leave the saved orders unchanged.
4. For changes to persistence, load a copy of an [older save](../migration/2.0.0.md), save it again and reopen it. Record the game time, simulation distance, staff, available stock and relevant policies.
