# Commands · Townsfolk CE 2.0.0

[Guide](../README.md) · [Русский](commands.ru.md) · [Professions](professions.md) · [Buildings](buildings.md) · [Items and crafting](items.md) · [Production chains](production-chains.md)

Both calendar commands require permission level 2. Run them in chat with the leading slash or in the server console without it. The calendar is shared by all villages and dimensions on the server.

## Check the date

```mcfunction
/townsfolk calendar
```

The village year has 96 days. Day 1 is Sunday and the first market is on day 5, Thursday. Markets repeat every seven days. The weekday of each festival changes from year to year.

## Set the date

```mcfunction
/townsfolk calendar set <day>
```

Replace `<day>` with a positive whole number counted from the start of year one. For example, `/townsfolk calendar set 69` selects the first harvest festival and `/townsfolk calendar set 97` starts year two.

Changing the date resets progress through the calendar day. The sun stays in place. Skipping days does not credit workshops with extra shifts. Sleep advances the calendar, while `/time set` changes the daylight clock.

## Festival dates

| Day of year | Festival | Gathering place |
| ---: | --- | --- |
| 1 | New Year | Bell |
| 23 | Easter | [Church](buildings.md#church) |
| 39 | Spring Fair | Bell |
| 53 | Midsummer | Bell |
| 69 | Harvest Festival | Bell |
| 81 | All Souls | [Graveyard](buildings.md#graveyard) |
| 91 | Christmas | [Church](buildings.md#church) |

## Minecraft commands for a test world

Run these in chat as a player with command access. Replace an ID using the item index.

```mcfunction
/give @s townsfolk:village_ledger
/give @s townsfolk:survey_tool
/give @s townsfolk:emblem_town_hall
/give @s townsfolk:contract_guard
```
