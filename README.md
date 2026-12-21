<p align="center">
  <img src="docs/assets/branding/townsfolk-ce.png" width="510" alt="Townsfolk Community Edition">
</p>

<p align="center">
  <strong>Village Management &amp; Life Simulation for Minecraft</strong><br>
  <strong>The City Watch · 2.0.1</strong><br>
  Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21
</p>

[Русский](README_RU.md) · [Website](https://dapadz.github.io/Townsfolk-Community-Edition/) · [Latest release](https://github.com/dapadz/Townsfolk-Community-Edition/releases/latest) · [Installation](docs/getting-started/installation.md) · [First village](docs/getting-started/first-village.md) · [Compare editions](docs/comparison/README.md) · [Handbook](docs/README.md) · [Changelog](CHANGELOG.md)

![Market day on the town square, with traders, musicians and the watch by the fountain.](docs/assets/screenshots/hero.png)

# Townsfolk Community Edition

Manage a village in Minecraft Java 1.21.1 with NeoForge. Hire residents for [57 professions](docs/reference/professions.md), build [60 types of buildings and plots](docs/reference/buildings.md) and plan patrols as families settle in and the local economy grows.

The baker is out of flour. There is plenty of wheat at the farm, but the miller’s shift hasn’t started. Wait for the miller, hire another worker or arrange a delivery from storage? In **Townsfolk Community Edition** each choice has a cost, and each worker has a home, a schedule and plans for the evening.

> **Eli created the original Townsfolk.** This independent, unofficial edition began with a decompilation of Eli’s closed-source mod. I have great respect for Eli’s work. I wanted to build on the systems I enjoyed, fix problems I encountered and play in Russian. I claim no authorship of the original and have no plans to monetize Eli’s project.

## What changes in Community Edition?

| Feature | Townsfolk by Eli · 1.8.1 | Community Edition · 2.0.1 |
| --- | --- | --- |
| Hiring | 18 contracts | **57 contracts** including millers, couriers, physicians, judges and 35 other new hires |
| Residents | 24 roles | **64 roles** including children, visitors and retirees |
| Construction | 25 building and plot types | **60 types**. Flats, workshops and shops can share a building |
| Clothing | 35 textures | **199 textures** including uniforms, costumes and overlays |

### Feeding a neighbourhood

| Original | Community Edition |
| :---: | :---: |
| [![Two farmers in a wheat field](docs/assets/comparisons/eli-farm.png)](docs/assets/comparisons/eli-farm.png) | [![A miller at the millstone and a grower beside vines](docs/assets/comparisons/ce-farm.png)](docs/assets/comparisons/ce-farm.png) |
| The chef baked bread directly from wheat. | A mill turns wheat into flour. A bakery needs flour and fuel. |

**One batch in CE** turns 3 wheat into 4 flour. A baker needs 3 flour and 1 coal or charcoal to bake 3 loaves. When the shelves are empty, the ledger lets you check grain stocks, the miller’s shift, the delivery and the bakery’s fuel supply.

### Living above the shop

| Two separate houses | Flats above workshops |
| :---: | :---: |
| [![Two homes with separate entrances](docs/assets/comparisons/eli-complex.png)](docs/assets/comparisons/eli-complex.png) | [![Two flats above a bakery and tailor shop with a shared staircase](docs/assets/comparisons/ce-complex.png)](docs/assets/comparisons/ce-complex.png) |

Both examples provide two beds. On the right the server recognises four spaces inside one building. Each flat has a bed, the bakery has two workstations and the tailor has one. Families and businesses share a staircase.

**[Compare gameplay](docs/comparison/gameplay.md)** · [Models and clothing](docs/comparison/visuals.md) · [Interface](docs/comparison/interface.md)

## 2.0.1 · The City Watch

In **2.0.1** you can assign guards to posts and neighbourhoods by shift. Residents look for dry river crossings. Check the [family view](docs/gameplay/society/families.md) to see what a couple needs, or open a [conversation](docs/gameplay/culture/city-life.md) to read earlier exchanges.

![Two guards and a dog on the square after dark](docs/assets/screenshots/scene-patrol.png)

In Eli’s original a guard could buy a wolf with personal savings. Now **the town commissions service dogs from the kennel and iron golems from the smith**. The mayor sets staffing targets and budgets for orders. Suppliers need materials and time to deliver.

The **Safety** tab brings patrol routes, shifts, supplies, cases and sentencing together. One stop marks a post. Two to sixteen stops form a loop. The server checks the streets between stops, including the return leg.

| [Route editor](docs/gameplay/security/guards.md) | [Street plan in the world](docs/assets/screenshots/patrol-plan.png) |
| :---: | :---: |
| ![Six stops on a map of the Northern Quarter](docs/assets/screenshots/watch.png) | ![The verified loop in gold and the guard’s current path in cyan](docs/assets/screenshots/patrol-plan.png) |

[Release notes](docs/updates/2.0.1-the-city-watch.md) · [Orders and supplies](docs/gameplay/security/defense.md) · [Law and court](docs/gameplay/security/law.md)

## Life in town

| [Jobs and crafts](docs/gameplay/professions/hiring.md) | [Farming](docs/gameplay/agriculture/farms.md) |
| --- | --- |
| ![A smith and an armorer at work](docs/assets/screenshots/scene-craft.png) | ![A beekeeper, baker and winemaker at the market](docs/assets/comparisons/ce-market.png) |
| Set staffing and hiring priorities. Workers need appropriate equipment, accessible stations and supplies. | Keep bees, plant vines or supply a dairy with milk. Each species needs suitable feed and housing. |
| **[Production and delivery](docs/gameplay/logistics/couriers.md)** | **[Treasury and services](docs/gameplay/economy/economy.md)** |
| ![A courier and carrier at a storehouse](docs/assets/screenshots/scene-delivery.png) | ![Clinic staff meeting a patient](docs/assets/screenshots/scene-clinic.png) |
| Couriers travel on foot or on horseback. A Farm & Charm cart increases capacity from 16 to 32 items. | Compare a hospital’s receipts with a week of wages and supply costs. Set aside payroll before ordering a golem. |
| **[Families and housing](docs/gameplay/society/families.md)** | **[Culture and leisure](docs/gameplay/culture/city-life.md)** |
| ![A family at home with a child](docs/assets/screenshots/scene-family.png) | ![An evening of music and dancing at the tavern](docs/assets/screenshots/scene-tavern.png) |
| Two neighbours can meet, date and get engaged. The couple looks for suitable housing before moving in. The family tree keeps their story across generations. | The square hosts fairs, residents find favourite meeting places and the town chronicle records the day’s events. |

**Town management.** The [Village Ledger](docs/comparison/interface.md) brings together maps, resident profiles, vacancies, stocks, budgets and the calendar. Away from the player, the town can still assign certain jobs and beds using its records. Catch-up work depends on available resources. Physical handovers and encounters require loaded participants.

[Professions](docs/reference/professions.md) · [Buildings and plots](docs/reference/buildings.md) · [Items and recipes](docs/reference/items.md) · [Production chains](docs/reference/production-chains.md)

## Installation

1. Back up the world. Use Minecraft Java 1.21.1, Java 21 and NeoForge 21.1.268.
2. Place `townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` in the `mods/` directory on the server and each client. Keep one Townsfolk version. Both English and Russian are included.
3. In a new world, start with a town hall, housing and food. Hang emblems above entrances, hire workers and check access to beds, storage and equipment.

[First village](docs/getting-started/first-village.md) · [Multiplayer](docs/getting-started/multiplayer.md) · [Upgrading](docs/migration/2.0.0.md) · [Configuration](docs/getting-started/configuration.md)

### Optional integrations

| Feature | Mods |
| --- | --- |
| Farming and cooking | Farmer’s Delight, Farm & Charm, Bakery, Meadow |
| Drinks | Vinery, Brewery, HerbalBrews |
| Furnishings and decoration | Another Furniture, Handcrafted, Macaw’s Furniture, Let’s Do Furniture |
| Roads | Chipped, Hearth & Timber |

See [all 16 integrations](docs/reference/compatibility.md) for tested versions and supported items. These mods are optional.

## Roadmap

The next compatibility check is a direct upgrade of a populated 1.8.1 town, including household beds, workshop inventories and court records. Future feature releases will be listed in the [changelog](CHANGELOG.md) once their scope is confirmed.

## Known limitations and feedback

Patrol validation covers loaded streets. In an existing world, check the [conversion settings](docs/getting-started/configuration.md#world) before the first load. The [troubleshooting guide](docs/troubleshooting/README.md) helps distinguish supply shortages from bugs.

Report bugs in English or Russian through **GitHub Issues → New issue → Bug report**. Include game, loader and mod versions, steps to reproduce and the result. Attach a ledger screenshot and a redacted log where useful. [Bug report template](.github/ISSUE_TEMPLATE/bug_report.yml)

For feature ideas, describe a specific situation in your town and the decision you would like to make in GitHub Discussions when available.

## Development

Run `./gradlew build javadoc` to build the mod and documentation, and `./gradlew runGameTestServer` for in-game scenarios. Use `gradlew.bat` on Windows.

[Build](docs/development/building.md) · [Architecture](docs/development/architecture.md) · [Versioning](docs/development/versioning.md) · [Contributing](CONTRIBUTING.md)

Original mod by **Eli**. The original metadata states **All Rights Reserved**. [Project origins](docs/development/provenance.md) · [NOTICE](NOTICE) · [LICENSE](LICENSE)
