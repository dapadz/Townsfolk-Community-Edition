# What changes for a mayor?

[Player guides](../README.md) · [Русский](gameplay.ru.md)

[Compare editions](README.md) · [Art](visuals.md) · [Ledger](interface.md)

## Bread for the market · Reworked

| Townsfolk · Eli 1.8.1 | Community Edition |
| :---: | :---: |
| [![Two farmers in a wheat field](../assets/comparisons/eli-farm.png)](../assets/comparisons/eli-farm.png) | [![Miller and vine grower](../assets/comparisons/ce-farm.png)](../assets/comparisons/ce-farm.png) |

**Original.** The chef used three wheat to make a loaf, with a possible intelligence bonus. Workers carried output to storage and obtained their own supplies.

**CE.** Hiring a miller and a baker splits production across two workplaces. The grain mill and the bakery have separate stocks. Couriers can help move purchases.

| Stage | Batch in CE | What can hold up the next sale? |
| --- | --- | --- |
| Farm → mill | 3 wheat → 4 flour | No wheat for sale, no millstone or no room in the chest |
| Mill → bakery | 3 flour + 1 coal or charcoal → 3 loaves | No money for supplies, no fuel or no accessible furnace or smoker |
| Delivery | 16 items per trip, 32 with a cart | No available courier or no clear exit for a cart |

**Integration.** The cargo cart comes from Farm & Charm. A courier can still travel on foot or on horseback. [Delivery guide](../gameplay/logistics/couriers.md) · [Recipes](../reference/production-chains.md)

## A shop with upstairs flats · New

| Townsfolk · Eli 1.8.1 | Community Edition |
| :---: | :---: |
| [![Two one-bed homes](../assets/comparisons/eli-complex.png)](../assets/comparisons/eli-complex.png) | [![Two businesses and two apartments](../assets/comparisons/ce-complex.png)](../assets/comparisons/ce-complex.png) |

The original has small, medium and large houses with 1, 3 and 6 beds. The example on the left contains two independent homes. The CE building on the right has two residential units above a bakery and a tailor shop. The upper floor keeps two beds while the ground floor adds three workstations. Each unit is marked separately. [Mark the rooms](../gameplay/buildings/survey.md) · [See the floor and bed controls](../assets/screenshots/apartments.png)

## A household of its own · Expanded

![A family with a child in a furnished flat](../assets/screenshots/scene-family.png)

The original matched residents using friendship, happiness and kinship, checked that spouses could move in together and required food and a spare bed for a birth. CE gives the relationship a timeline. Two completed dates can lead to engagement. A wedding waits until a suitable home is reserved. A childless couple needs at least three accessible beds in the same home.

If an engaged couple keeps waiting, check the destination and the route to each bed. [Family requirements](../gameplay/society/families.md)

## Can the town afford another guard? · Expanded

Eli’s town already collected taxes, exported surplus goods and paid selected workers. CE adds municipal service income, staff bonuses, a payroll reserve and a budget forecast. A busy hospital can still cost more than it collects.

![Municipal service fees and reserves](../assets/screenshots/tariffs.png)

In **Economy → Budget → Services** compare a week of receipts with wages, bonuses and supply costs. Check the money available for orders before changing defender targets. [Treasury](../gameplay/economy/economy.md) · [Bank](../gameplay/economy/bank.md)

## Streets, dogs and golems · Reworked

| Decision | Eli 1.8.1 | Community Edition |
| --- | --- | --- |
| Where to walk | Six random stops around a post, or building entrances | Automatic street patrols or a named loop of up to 16 stops assigned by shift |
| Who buys a dog | A guard with at least 14 emeralds could spend 10 on a wolf or request one from the tamer | The town can order a service dog from a kennel for 11 emeralds and assign it to an officer |
| Who builds a golem | No municipal forge order | The treasury funds materials and 6 emeralds of labour. The forge needs 36 iron ingots and a pumpkin |

**Fixed.** Routine patrols reject indoor stops and check street access. A guard may still enter a building for treatment or supplies. [Service orders](../gameplay/security/defense.md) · [Patrol editor](../gameplay/security/guards.md)

## Following a case · Expanded

![Judge and guards at a hearing](../assets/screenshots/scene-court.png)

The original covered theft, murder, witnesses, arrests, fines and jail. A murder case could call for a pardon or conviction. CE separates investigation, court review, sentencing and archived cases. The mayor can set rules by offence and check whether a sentence is waiting for a cell. [Court and laws](../gameplay/security/law.md)

## Away from the town hall · Reworked

In the original, unloading the town hall could interrupt the active roster, tax collection and social events. CE can handle bed assignments and some applications from records, then reconcile eligible missed shifts. Loaded workshops and actual supplies still matter. The ledger does not keep every district loaded.
