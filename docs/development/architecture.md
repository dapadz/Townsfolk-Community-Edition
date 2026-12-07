# Architecture of Townsfolk Community Edition

[Documentation](../README.md) · [Русский](architecture.ru.md) · [Contributing](../../CONTRIBUTING.md)

The server owns the simulation. Each dimension has its own village manager and saved data. All dimensions share the calendar held by `VillageClock` in the overworld. A village stores shared decisions such as bed reservations, prices and warrants. Loaded residents act on those decisions through Minecraft goals. The client presents a snapshot and sends requests to the server.

## Patrols in the village book

The Safety tab has ID 10. Its position between Economy and Calendar leaves the saved identifiers of the other tabs intact. `BookSafety` owns the subpage and guard selection. `BookPatrol` coordinates immutable `PatrolDraft` revisions with `PatrolMap` and `PatrolPanels`.

1. [PatrolEdit](../../src/main/java/com/eli/townsfolk/network/book/PatrolEdit.java) accepts up to 16 stops. Preview requires the ledger and proximity to the town. Saving or deleting also requires governing rights and a position inside the town.
2. The server resolves distinct street positions. `StreetRoute.between` checks one leg per tick across all players, including the return leg of a multi-stop route. The server rechecks earlier legs in case construction has blocked them. Preview returns the checked path without changing orders.
3. `PatrolRoutes` rejects stale versions and publishes a valid edit to every assigned guard. A personal edit can detach one guard while preserving the other assignments.

`GuardPatrolGoal` drives movement. `VillageDebugData` reports the active navigation nodes separately from the checked plan. `WatchOverlay` draws a single guard and skips discontinuities. The overlay never asks the client to invent a path between distant stops.

## Package guide

All Java packages below are relative to [com.eli.townsfolk](../../src/main/java/com/eli/townsfolk). Start at `Townsfolk` for registration, `TownsfolkConfig` for settings and `ModEvents` for game events.

| Responsibility | Package and entry points |
| --- | --- |
| Per-dimension state and scheduled work | [village](../../src/main/java/com/eli/townsfolk/village) · `VillageSavedData`, `VillageManager`, `VillageTask` |
| Town state and persistence | `village.Village`, `village.VillagePersistence` |
| Entity lifecycle and synchronized data | [entity](../../src/main/java/com/eli/townsfolk/entity) · `TownsfolkEntity` delegates to [resident components](../../src/main/java/com/eli/townsfolk/entity/resident) |
| Movement and decisions | [TownsfolkEntity](../../src/main/java/com/eli/townsfolk/entity/TownsfolkEntity.java) · `nav` handles routes, `guard` handles the patrol and combat goals |
| Book data, actions and views | [village.book](../../src/main/java/com/eli/townsfolk/village/book) → [network.book](../../src/main/java/com/eli/townsfolk/network/book) → [client.screen.book](../../src/main/java/com/eli/townsfolk/client/screen/book) |
| Building editor and floor plans | `network.survey`, `client.screen.survey` |
| User-facing text | `text.Text` and [both language files](../../src/main/resources/assets/townsfolk/lang) |

The [village](../../src/main/java/com/eli/townsfolk/village) package holds the shared lifecycle and the following feature packages.

| Feature | Start here |
| --- | --- |
| Buildings, families and homes | `building.BuildingScanner`, `family.FamilyHousing`, `family.FamilyBedPlanner`, `family.HouseholdRecords` |
| Jobs, resources and delivery | `work.VillageHiring`, `production.BackgroundWork`, `logistics.SupplyRoutes` |
| Farming, cooking and brewing | `farming.FarmAssignments`, `food.KitchenRecipes`, `food.DrinkProduction` |
| Healthcare, venues and lodging | `health.Hospital`, `hospitality.VenuePolicy`, `hospitality.InnBookings` |
| Events, dialogue, parish and missions | `community.Dialogue`, `culture.Parish`, `mission.Missions` |
| Patrols, alarms and orders | `security.VillageWatch`, `security.CityDefense`, `security.DefenderPatrol` |
| Investigations and sentences | `justice.GuardDispatch`, `justice.VillageJustice`, `justice.CourtDocket` |
| Payments and projections | `economy.VillageEconomy`, `economy.VillagePayroll`, `economy.BudgetForecast` |
| Reports and map data | `book.VillageOverview`, `book.LedgerReport`, `book.VillageTerrain` |

## Following a defense order

1. A book panel sends the requested number of dogs or golems. The server checks authority and validates the requested value.
2. `CityDefense` looks for an equipped supplier and records a quote if the municipality can afford it. A trained dog keeps the original wolf UUID. A forge order locks stock against competing sales.
3. The supplier must be present for work to advance. At delivery the server checks stock, the exit and funds again. Payment releases the quote. The unit and outstanding orders are saved with the town.
4. The next book snapshot includes the status, costs and progress. Merely opening a report must never debit a wallet or execute a purchase.

## What to preserve

- Money uses hundredths of an emerald. Keep projections separate from ledger entries.
- Calendar dates use days. Production counts ticks worked at a loaded site. Sleeping and changing the calendar do not grant production time. An interrupted goal must preserve valid appointments and release abandoned claims.
- Distinguish an unloaded resident from a deceased resident. Use `world.LoadedChunks` for checks that must avoid chunk generation.
- Preserve the original NBT keys, registry IDs and synchronized field order. `VillagePersistence` restores shared state, while `TownsfolkEntity` and its components share a flat resident tag. Test loading old records and saving them again.
- A dedicated server must load common code without resolving client classes. Keep protocol changes coordinated with `network.ModNetwork` and install matching client and server builds.
- Check external integrations that import internal classes, target them through mixins or access them by reflection when moving Java packages. World and network compatibility alone cannot verify these integrations.

Use [JUnit](../../src/test/java/com/eli/townsfolk) for deterministic rules and [GameTest](../../src/gameTest/java/com/eli/townsfolk) for loaded worlds, pathfinding, inventory transfers and goal interruption. A scenario that advances the calendar with fixed staffing tests the ledger under those assumptions. Normal play also depends on supply, distance and working hours.

[Building](building.md) · [Testing](testing.md) · [Save migration](../migration/2.0.0.md)
