# Configure Townsfolk CE 2.0.0

NeoForge creates **`config/townsfolk-common.toml`** in the game instance or server directory. In single-player, edit the instance that opens the world. In multiplayer, the host's settings control the simulation. Each installation has its own file.

1. Launch once to generate the file. On a client you can quit at the main menu. On a new dedicated server, use a temporary world for this first start.
2. Stop the game or server. Copy the file before editing. Change values under the existing headings, keeping each heading and key only once.
3. Save and restart. Use lowercase `true` and `false` and a decimal point in fractional values. Check `logs/latest.log` if a value resets.

<a id="world"></a>
## World conversion

The following settings in `[world]` apply when villagers and villages load.

| Key | Default | Effect when enabled |
| --- | --- | --- |
| `convertVillagers` | `true` | Replaces eligible ordinary villagers with Townsfolk residents. |
| `protectTradedVillagers` | `true` | Exempts villagers with prior trades or higher levels from replacement. |
| `convertVillages` | `true` | Adapts naturally generated villages, including emblems, shared storage and guard posts. |

To keep vanilla villagers **and** their buildings, edit this section **before entering the world**.

```toml
[world]
convertVillagers = false
protectTradedVillagers = true
convertVillages = false
```

Changing these settings affects future conversions. To recover a previous state, use a backup from before conversion. See [migration](../migration/2.0.0.md).

## Simulation

Under `[simulation]`, monetary values use hundredths of an emerald. Days refer to in-game days.

| Key | Default | Range and effect |
| --- | --- | --- |
| `crime` | `true` | Allows spontaneous theft, pickpocketing and assault. Hardship increases the risk. |
| `buildingsPerScan` | `3` | 1–64 buildings per village survey pass. Smaller batches reduce work per pass and delay updates. |
| `illness` | `true` | Allows new illnesses. Residents can still suffer injuries with this off. |
| `naturalDeath` | `true` | Allows death from old age. |
| `lifespanDays` | `300` | 20–10000. Approximate lifespan, with individual variation. |
| `dailyPension` | `100` | 0–100000. The default pays one emerald a day. |
| `sickPayPercent` | `60` | 0–100. Maximum percentage paid by the town for a shift lost to severe illness. |
| `temporarySickCover` | `true` | Allows unemployed adults to cover sick workers at supported sites. |
| `saddleDrop` | `0.55` | −1.0 to 1.5 blocks. Increase to lower a rider into the saddle. |

## Raids and guards

| Section | Key | Default | Range and effect |
| --- | --- | --- | --- |
| `[raids]` | `enabled` | `true` | Enables Minecraft raids in Townsfolk villages, including Raid Omen. |
| `[raids]` | `chancePerEvening` | `0.04` | 0.0–1.0. Each eligible evening with a player present has a 4% chance by default. |
| `[raids]` | `minimumPopulation` | `10` | 0–1000 residents required for a spontaneous raid. |
| `[raids]` | `daysBetweenRaids` | `7` | 0–1000 days before another spontaneous raid in the same town. |
| `[watch]` | `baseHealth` | `24` | 16–80 health points per guard before vitality and veterancy bonuses. |

To allow raids only through Raid Omen, keep `enabled = true` and set `chancePerEvening = 0.0`.

## Municipal wages

Each `[wages]` key accepts 0–100000 per full productive shift. Each job has a separate line in the file. For example, `guard = 300` budgets three emeralds for one full shift.

| Default | Keys |
| --- | --- |
| `200` | `mayor`, `trader`, `guard_cook`, `bath_attendant`, `groom`, `church_attendant`, `groundskeeper` |
| `300` | `guard`, `teacher`, `jailer`, `nanny` |
| `400` | `doctor`, `firefighter`, `apothecary`, `judge` |
| `500` | `physician` |

The historical key `doctor` sets the **nurse's** wage. Use `physician` for the physician. After changing pay, check [the town budget](../gameplay/economy/economy.md) and [hiring](../gameplay/professions/hiring.md).

## Settings you can change in game

- **Village Ledger → Economy → Budget → Rates** controls local service fees and the reserve. Open **Policies** for tax and export settings.
- **Map** saves your layer choices in `config/townsfolk-map.properties`. The defaults show buildings, residents and paths, with territory and watch markers off. [World patrol display](../gameplay/security/guards.md) has separate controls.
- The [calendar commands](../reference/commands.md) use the same date across towns and dimensions.

[Server setup](multiplayer.md) · [Troubleshooting](../troubleshooting/README.md)

[Documentation](../README.md) · [Русский](configuration.ru.md)
