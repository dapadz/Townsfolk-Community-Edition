# Troubleshooting Townsfolk CE 2.0.1

Start with the symptom below. For problems that appeared after an update, keep the original save untouched and test with a copy. See [migration and recovery](../migration/2.0.0.md).

## The game stops during launch or the mod is missing

1. Check the game directory of the active launcher profile. Confirm **Minecraft Java 1.21.1**, **Java 21** and **NeoForge 21.1.268**.
2. Keep one `townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` in `mods/`. Move any other JAR with the `townsfolk` ID outside the folder.
3. Inspect the first loading error in `logs/latest.log`. Check missing dependencies against [optional integrations](../reference/compatibility.md).
4. Try [a fresh instance](../getting-started/installation.md) with just NeoForge, Townsfolk and a new test world. Keep your regular modpack and its world together.

## A player cannot connect

Compare the server and client copies of the JAR, Minecraft and NeoForge. Make sure both sides restarted after any change. Read both logs around the failed join and check the first missing mod or incompatible version. Follow [server setup](../getting-started/multiplayer.md).

## Villagers changed unexpectedly or stayed vanilla

Check `[world]` in the host's `config/townsfolk-common.toml`. `convertVillagers` controls residents and `convertVillages` controls buildings. With `protectTradedVillagers = true`, prior trades and higher levels can exempt residents. To undo a conversion, restore a pre-conversion backup after reviewing [the settings](../getting-started/configuration.md#world).

<a id="hall"></a>
## The town hall is missing or the ledger opens another village

- Check for a **Town Hall Emblem** in an item frame directly above a detectable door. Keep a clear space outside for officials. Stay near the frame while the area loads and the game scans it.
- A new hall must lie outside existing towns. The game also checks for another town within 144 blocks, measured against its territory.
- Use the **Village Ledger** near the intended hall. It searches for the closest village within 160 blocks. The **Village Handbook** opens reference pages.
- See [Your first village](../getting-started/first-village.md) and [building checks](../gameplay/buildings/survey.md).

## I can read the ledger but cannot change a setting

Hold the ledger, step inside town and check the charter by sneak-right-clicking the Mayor. In Survival, the holder governs. A free town requires 35 trust points with its Mayor. Check the [permission table](../getting-started/multiplayer.md) for operators and zone editing.

## Jobs stay open or production stalls

1. Check the building's recorded beds, storage and workstations. [Verify paths](../gameplay/buildings/survey.md) from the entrance to each required block.
2. In **Vacancies**, check the target and hiring status. Allow the 09:00–11:00 application window. For municipal hiring, check available town cash against [hiring requirements](../gameplay/professions/hiring.md).
3. Put a small batch of ingredients and fuel at the workplace. If production resumes, check suppliers, money and [deliveries](../gameplay/logistics/couriers.md). Compare the [recipe and equipment](../reference/production-chains.md).

## The tamer has animals but no offspring

Check that breeding is enabled, there is room in the [pet nursery](../gameplay/agriculture/farms.md) and two adult village cats or two adult village wolves can reach each other. Keep them less than eight blocks apart. Supply two portions of the right food and check the tamer’s status.

## A resident cannot cross a river or use a chair

Check both ends of the bridge, the height of the deck and the space between railings. A waterlogged lower slab leaves the resident’s feet in water. Use a dry surface, such as a full plank block. Near furniture, leave a clear aisle beside the chair and enough space above it to stand.

## The treasury is shrinking or defender orders are waiting

Check **Economy → Budget → Plan**. Compare a week of receipts and expenses because taxes arrive weekly. Look for wage arrears, active orders and the reserve. New orders use the remaining funds. In **Safety → Defenders**, check the requested total, supplier, materials and progress. See [budget](../gameplay/economy/economy.md) and [defenders](../gameplay/security/defense.md).

## A patrol fails validation or the route is invisible

In **Safety → Patrols**, move stops onto dry, open streets in loaded areas. Keep consecutive stops within 96 blocks, including the return leg. Check and save the route, assign it to a guard and check the shift. Follow [the route editor guide](../gameplay/security/guards.md) for rejected stops.

**Map → Watch** shows numbered stops. For the live patrol use **Safety → Trace in world**, choose an on-duty guard and enable the desired layers. A guard responding to danger may have paused the patrol.

![Guard selection and individual layers](../assets/screenshots/watch-settings.png)

## No new families or court cases

- Check for eligible adults and completed dates. Keep meeting places loaded. An engaged couple without children needs at least three reachable beds in one suitable home. See [families and housing](../gameplay/society/families.md).
- For a couple with three beds, read the status on their profile. Check the wedding date, both parents’ schedules and the child’s bed. Births take place at home, with a wait of 3–5 town days between children in the same family.
- Check `crime = true` under `[simulation]` on the host. Spontaneous offences are probabilistic. Review the filters and archive under **Safety → Court**. See [law and investigations](../gameplay/security/law.md).

## A building update is slow

Stay near the edited site and allow another survey pass. The default `buildingsPerScan = 3` spreads the work over several passes for larger towns. Raising it can increase server load. Check the [simulation settings](../getting-started/configuration.md) before changing it.

## What to include in a report

Give the exact mod, Minecraft, Java and NeoForge versions, whether the world is local or shared, the steps to reproduce and what you expected to happen. Include any relevant configuration changes, nearby buildings, the in-game time and a screenshot if useful. For a crash, include the relevant log excerpt or crash report. Remove personal paths, server addresses and private chat before sharing.

[Documentation](../README.md) · [Русский](README.ru.md)
