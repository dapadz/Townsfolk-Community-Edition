# Production chains · Townsfolk CE 2.0.0

[Guide](../README.md) · [Русский](production-chains.ru.md) · [Professions](professions.md) · [Buildings](buildings.md) · [Items and crafting](items.md) · [Commands](commands.md)

Use these quantities to stock workplaces. Each row describes one possible employee batch. Workers choose tasks based on demand, existing stocks and available materials. One shift may include several batches or none. For crafting by hand, open the item index.

**Before opening a workshop**, mark the building, install the equipment, assign a worker and leave space in accessible storage. Fuel in these tables means **one coal or charcoal** per batch.

## Wheat, flour and bread

[Farm](buildings.md#farm) → [Mill](buildings.md#mill) → [Bakery](buildings.md#bakery)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Miller](professions.md#miller) | 3 wheat | 4 flour |
| [Miller](professions.md#miller) | 2 feed grains + 1 carrot | 4 mixed feed |
| [Miller](professions.md#miller) | 3 flour + fuel | 3 bread |
| [Baker](professions.md#baker) | 3 flour + fuel | 3 bread |
| [Baker](professions.md#baker) | 1 pumpkin + 1 egg + 1 sugar + fuel | 1 pumpkin pie |
| [Baker](professions.md#baker) | 2 wheat + 1 cocoa bean + fuel | 8 cookies |
| [Baker](professions.md#baker) | 3 flour + 1 fruit + fuel | 3 harvest loaves |

**Example.** Nine wheat supply three milling batches. The resulting twelve flour and four coal supply four baking batches for twelve loaves. Place a millstone at the mill. A miller with a furnace or smoker can also bake plain bread while fewer than 12 loaves are on sale there.

The bakery makes harvest loaves on days 68 and 69 of each year if it has fewer than eight for sale. Supply fruit in advance.

## Milk, cream and butter

[Cowshed](buildings.md#cowshed) / [Goat pen](buildings.md#goat_pen) → [Cheese dairy](buildings.md#cheese_dairy)

Enable milking, feed the adult animals and leave empty buckets. At the dairy provide a cauldron. Each batch uses one milk bucket or four milk bottles from Farmer’s Delight, and returns the empty containers.

**Choose one product per milk batch.** Milk alone yields 3 cheese. Add one bowl for 4 cream, one egg for 4 cottage cheese or one sugar for 4 yogurt. The cheesemaker favours products in shortest supply. Two cream make two butter when butter stock is below four.

## Drink production

[Brewery](buildings.md#brewery)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Brewer](professions.md#brewer) | 2 hops + 3 wheat | 2 mugs of beer |

[Vineyard](buildings.md#vineyard) → [Winery](buildings.md#winery)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Winemaker](professions.md#winemaker) | 2 grapes + 1 glass bottle | 1 wine |

In the base game, place a barrel inside the marked site. A winemaker can work at a vineyard if it has a barrel. Both recipes pause at 24 units for sale. Brewery and Vinery integrations can change the stations and recipes.

## Metalwork and guard equipment

[Mine](buildings.md#mine) → [Forge](buildings.md#forge) → [Armorer’s workshop](buildings.md#armorer_shop) → [Armoury](buildings.md#armoury)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Blacksmith](professions.md#blacksmith) | 4 raw iron, copper or gold of one kind + fuel | 4 matching ingots |
| [Armorer](professions.md#armorer) | 2 iron ingots + 1 log or plank | 1 iron sword or 1 spear |
| [Armorer](professions.md#armorer) | 1 iron ingot + 2 logs | 1 shield |
| [Armorer](professions.md#armorer) | 3 string + 1 log or plank | 1 bow |
| [Armorer](professions.md#armorer) | 1 flint + 1 feather + 1 stick | 4 arrows |

**Supply example.** For a sword and shield, budget three ingots and three logs. A stack of 32 arrows takes eight batches. Keep the armourer’s workshop and the armoury distinct. The armourer manufactures equipment and guards collect it from armoury storage.

## Municipal orders

Set targets in **Safety**. The town checks available funds. Orders advance with the supplier at an equipped, loaded workplace. Leave room outside for handover.

[Forge](buildings.md#forge) · [Blacksmith](professions.md#blacksmith)

**Iron golem.** Reserve 36 uncommitted iron ingots in forge containers and provide one pumpkin, plain or carved. The quote includes 6 emeralds for labour plus the value of the materials. Assembly takes 16,000 work ticks. Smelting all the iron from scratch would take nine batches, 36 raw iron and nine fuel.

[Pet nursery](buildings.md#pet_pasture) · [Tamer](professions.md#tamer) → [Barracks](buildings.md#barracks)

**Patrol dog.** Build barracks and allow animal sales at the nursery. Keep a healthy adult wolf available for sale beyond the breeding pair. The town pays 11 emeralds. Training takes 12,000 work ticks. Supply meat and wolf armour at the barracks.

## Tools and household goods

[Forge](buildings.md#forge) → [Tool workshop](buildings.md#tool_workshop)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Toolmaker](professions.md#toolmaker) | 2 iron ingots | 1 pair of shears |
| [Toolmaker](professions.md#toolmaker) | 3 iron ingots | 1 bucket |
| [Toolmaker](professions.md#toolmaker) | 6 cobblestone + 1 iron ingot | 1 millstone |
| [Toolmaker](professions.md#toolmaker) | 1 log | 8 sticks, 4 bowls or 1 flute |

[Sheepfold](buildings.md#sheepfold) → [Tailor shop](buildings.md#tailor_shop)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Tailor](professions.md#tailor) | 4 wool at a loom | 1 outfit |

[Library](buildings.md#library)

| Worker | Supplies for one batch | Output |
| --- | --- | --- |
| [Writer](professions.md#writer) | 3 paper + 1 leather at a lectern | 1 book |

## Medical supplies

[Herbalist hut](buildings.md#herbalist_hut) → [Hospital](buildings.md#hospital)

[Herbalist](professions.md#herbalist) · One flower, one red or brown mushroom and one glass bottle make one herbal remedy.

[Apothecary](professions.md#apothecary) · Keep a brewing stand and supplies in the hospital. The apothecary prioritises the least stocked of eight medicines. Production stops at two doses per bed, with a minimum target of four across all medicines. A six-bed ward therefore needs twelve doses in total.

| Medicine | Ingredients per dose |
| --- | --- |
| [Healing tincture](items.md#herbal_remedy) | flower + (red mushroom or brown mushroom) + glass bottle |
| [Herbal tea](items.md#herbal_tea) | flowers + glass bottle |
| [Bandage](items.md#bandage) | wool + string |
| [Fever tonic](items.md#fever_tonic) | flowers + sugar + glass bottle |
| [Healing salve](items.md#healing_salve) | flowers + (brown mushroom or red mushroom) + wheat seeds |
| [Splint](items.md#splint) | 2 × stick + string |
| [Recovery broth](items.md#recovery_broth) | (brown mushroom or red mushroom) + carrot + bowl |
| [Potent remedy](items.md#potent_remedy) | flowers + (brown mushroom or red mushroom) + glowstone dust + glass bottle |
