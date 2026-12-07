# Town treasury

[Handbook](../../README.md) · [Русский](economy.ru.md)

![Service rates and treasury reserve](../../assets/screenshots/tariffs.png)

Open **Village Ledger → Economy → Budget**. Readers can inspect balances and rules. To change rates, hold the ledger inside the town with management rights.

## Find a deficit

1. **Plan** compares cash, existing commitments and funds for new orders. Check uncollected tax and the estimate for the end of the week.
2. Choose a week or 30 days in the chart and open expenses. Compare wages, pensions, bonuses, purchases, meals, repairs and defence contracts. Tax collections are weekly, so one quiet day can be misleading.
3. **Services** links each building's seven-day result to its profile. The result includes receipts, assigned staff wages, bonuses and town-funded supplies. Shared costs can appear only in the main journal.
4. **Trade** explains stalled exports. Check for a loaded town hall, a mayor or town trader, a shop worker and available surplus. Select a contract that matches production. Set export intensity under **Policies**.

The treasury journal tracks municipal settlements. Private purchases appear in the transaction list. Moving emeralds between chests manually changes the balance without recording a sale.

## Wages, tax and reserves

The town pays for work performed. At standard rates two full guard shifts cost 6 emeralds, a medical shift 5 and a bath attendant shift 2. That totals 13. Collecting 30% of all those wages returns 3.90, leaving 9.10 to cover from other revenue.

Every seven days the town assesses tax on wages paid and sales profits. Work costs reduce taxable receipts. Unused deductions carry forward. Collection protects 1.20 emeralds for food plus committed purchases and deliveries. Unpaid tax carries forward. [Bank deposits](bank.md) remain intact. Paying at 25% costs one mood point and 30% costs two. Further payments that week incur no extra mood penalty.

Committed orders include accepted [defence contracts](../security/defense.md). Free cash excludes active shifts, orders, unpaid wages and pension debts. **Available for new orders** also protects future wages and pensions. Under **Rates**, set a buffer of 0–7 days, initially two. It limits defender purchases and repair, celebrations and startup advances. Essential supplies and payments to residents can continue from available funds.

## Service charges

| Service | Standard price in emeralds | Payment trigger |
| --- | --- | --- |
| Bathhouse | 0.25 | Guest reaches their place |
| Market stall | 0.50 | Seller brings goods to an operating stall |
| Stable horse | 0.15 | Carrier or courier departs with cargo |
| [Hospital](../society/health.md) | Hospital rates | A clinician provides care |
| [Municipal room](../buildings/lodging.md) | Bed category | Guest pays for a night or renews |

The first three fees apply once per game day. Children and visitors who would fall below the 1.20 food allowance are exempt. Stall and horse hire count as work costs.

Receipts go to the treasury. Staff normally earn 10% of service revenue, rounded down to hundredths. Managers can set 0–30%. Medical bonuses exclude medicine costs. Subsidies reduce patient bills and appear in the hospital report without generating a treasury transfer. Stalls carry no staff bonus.

## Exports and weekly contracts

The trade office checks loaded shops several times a day. Restocking can restart shipments that same day. Used quotas and contract progress survive restarts.

Daily quota equals export level × (8 + population), counting up to 56 residents. One item type gets up to half the quota with a minimum allowance of eight units, capped by the remaining total. Batches hold up to eight units. The town receives one sixth of the normal export price and sellers receive the rest.

| Export level | Minimum food stock | Minimum other stock |
| --- | --- | --- |
| 0 · Off | — | — |
| 1 · Cautious | 48 | 12 |
| 2 · Steady | 24 | 6 |
| 3 · Brisk | 12 | 4 |
| 4 · Aggressive | 8 | 4 |

Minimums apply per item type at each supplier. Meals, grain and feed may need higher reserves for residents, animals and upcoming events. Seeds, reserved orders, golem materials and items with durability are protected.

Weekly orders accept mixed goods or a category such as food, building materials or other products. The first matching shipment fixes the category and volume until the tax week ends. Volume is 16 units plus two per resident, capped at 96. Choosing **None** pauses credit while retaining progress for that week.

On completion, the external buyer pays the town once more, 25% of the contracted value for a mixed order or 50% for a specialised order. Only the contracted volume earns this premium. Ordinary sales revenue remains even if the contract falls short.

## Read the forecasts

The 7-day forecast averages up to seven completed days and the 30-day forecast up to 29. Taxes and contract premiums use whole weeks. Less than a week's receipts count as one week. Initial projections use planned wages and pensions and may shift considerably before the first full tax period.

One-off defence purchases, advances, fines, recovered thefts and unclassified transactions do not recur in the projection. Cash runway uses the weekly spending rate. To compare policies, hold tax and paid shifts steady for four weeks and track export receipts, production costs and food stocks together.

[All guides](../../README.md)
