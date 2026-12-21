# Townsfolk Community Edition · Changelog

[Русский](CHANGELOG.ru.md) · [Player guides](docs/README.md) · [Versioning](docs/development/versioning.md)

## 2.0.1 — The City Watch

- **Stability and travel.** Fixed a server crash when a resident finished a trip. Residents seek dry crossings, check the route again when a bridge changes and can swim back to shore. They avoid Vinery furniture and check for a free aisle before sitting.
- **Patrols.** The watch can distribute guards by shift across posts and neighbourhoods while preserving orders. Blocked stops keep their original numbers.
- **Families.** Couples can reserve housing while another wedding is scheduled. After two postponements the next couple gets a turn. Births take place at home, with priority for eligible couples with fewer children together.
- **Pet nursery.** Tamers check other pairs when feed is missing for one species. The nursery can seek a mate for a lone cat or wolf even with a pair of the other species.
- **Residents.** The family tree groups relatives by generation. Profiles show family status. Conversations separate speakers and keep recent exchanges. Nearby street dialogue has optional subtitles.
- **Multiplayer.** Update both clients and server to 2.0.1 for protocol `26-town-life`. Street checks and family events need loaded areas.

[Release notes](docs/updates/2.0.1-the-city-watch.md) · [Existing worlds](docs/migration/2.0.0.md) · [Patrol settings](docs/gameplay/security/guards.md)

## 2.0.0 — The City Watch

First Community Edition release for Minecraft 1.21.1 and NeoForge. Includes the gameplay changes developed before the CE name was adopted.

- **New.** A dedicated Safety tab, named routes, shared assignments, route validation, city-funded service dogs and forge contracts for golems.
- **Expanded.** Specialisations, shift coverage, supplies, municipal service income, reserves, public payroll and case management.
- **Reworked.** Patrols follow accessible streets. A single guard’s current path and checked route can be viewed separately.
- **Fixed.** Indoor stops, lines across roofs, empty waypoint counters, interrupted dates and timing conflicts between theft and sleep.
- **Compatibility.** Keep one Townsfolk JAR per installation. The existing `townsfolk` namespace is retained.

[Illustrated release notes](docs/updates/2.0.0-the-city-watch.md) · [Save migration](docs/migration/2.0.0.md) · [Original vs CE](docs/comparison/README.md)

## Before Community Edition

[Development archive in Russian](docs/updates/archive/README.md) · [Original source and credits](docs/development/provenance.md)
