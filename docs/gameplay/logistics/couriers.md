# Local deliveries

[Handbook](../../README.md) · [Русский](couriers.ru.md)

## Set up a courier

1. [Assign a town courier](../professions/hiring.md) to a stable or mark a courier yard with a work chest and an open exit. A contract uses paper, a chest and leather. Its emblem uses an item frame, chest and lead.
2. The building hires one courier by default. Hiring settings allow zero to four.
3. Provide a free unnamed adult horse from the stable herd or inside the yard's marked parking area. Put an unmarked saddle in the chest if needed.
4. For Farm & Charm, leave an empty, closed cargo cart (`farm_and_charm:cart`) beside the horse in the parking area. Couriers leave other people's horses and open, named or player-stocked carts alone. Allow a two-block-wide exit.

Hitching a cart raises trip capacity from 16 to 32 items. Couriers ride without a cart or walk without a horse. At the destination they leave the horse and cart near the entrance and walk to the chest. Cargo is visible in the cart or carried in hand on foot.

## Choose a collection distance

Open the stable or yard profile. The town-wide collection threshold accepts 1–256 blocks, initially 48 inclusive.

| Route | With a courier available |
| --- | --- |
| Farm to mill, 16 blocks by a direct path | Miller collects grain |
| Nearby doors separated by a river, 65 blocks via the bridge | Courier delivers |
| Farm to kitchen, 169 blocks | Courier delivers ingredients |
| Kitchen to tavern, 94 blocks | Courier delivers food |

Buyers check trade marks, unreserved stock, price, seller assignment and budget. The closest eligible supplier wins, with price breaking ties. A distant farm gains no preference from courier availability.

Distance follows pedestrian routes between entrances, including gates and detours. Measurements are cached for 600 ticks. When navigation is busy the search waits. If a route cannot be measured, a straight-line lower bound lasts 80 ticks. The courier must still collect the cargo in person.

Couriers group up to four compatible orders, prioritising urgent goods, then food and milk. Trips can share a pickup, destination or nearby pickups heading the same way. Each batch holds up to 16 items. A buyer can wait 120 ticks for urgent goods or 480 otherwise before collecting personally. Without a courier or money for a fee, collection remains available. Innkeepers shop outside service hours.

## Follow payment and cargo

- Until pickup, the purchase is reserved. Loading pays the seller. Handover pays the courier 10% of each batch price, rounded up. Personal collection is free.
- If a courier stops with paid goods, the buyer may collect them directly after 200 ticks without a fee.
- At a destination chest the courier can take back trade-marked empty buckets, bottles, mugs and bowls accepted by the supplier. Personal and reserved items stay put. Returns incur no second sale or commission.
- Inspect the base, supplier or recipient to see goods, quantity, route and charge. The courier profile shows the load and links to the map. Pending personal pickups have a separate status.

## Older saves and unloaded areas

In new towns carriers handle external trade. In saves without delivery settings, carriers accept local orders until the first town courier arrives. They can finish existing trips. A threshold change cancels only unpaid orders that now qualify for local collection.

Paid cargo stays with its courier. Town records keep the shipment and expected arrival so incoming stock counts towards demand even while the courier is unloaded. After a restart, unpaid requests require supplier confirmation of stock, price and worker assignment.

Travel in inactive areas uses game ticks, estimated at four per block mounted or seven on foot, with a 40-tick minimum. Chunks stay unloaded. Transfer and final payment wait for the courier, recipient and storage to be available. A full chest leaves cargo with the courier. Offline server time does not count.

[Farm production](../agriculture/farms.md) · [Town budget](../economy/economy.md)

[All guides](../../README.md)
