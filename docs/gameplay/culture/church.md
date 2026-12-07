# Church, graveyard and family archive

[Handbook](../../README.md) · [Русский](church.ru.md)

## A twelve-plot example

The example uses all six memorial designs. Build the path, lighting, trees and hedge as part of the site. The town places a stone and flower bed on clear ground.

![Two rows facing a shared aisle](../../assets/screenshots/aisle.png)

## Plan a graveyard

Open **Village Ledger → Buildings** and select the graveyard. The upper plan shows the current arrangement with north at the top. Click a stone or a name below the plan to open the memorial page.

1. Choose rows along the longest side, west to east or north to south. Paired rows face a common aisle. Plan 1–64 plots, gaps of 1–3 blocks and an aisle 1–4 blocks wide. Automatic spacing tries two blocks, then one if space is tight.
2. Align with the centre or entrance. Missing entrance markers fall back to the centre. Fill from the centre, entrance or in sequence. Enable **Keep relatives together** to favour the same row for spouses and close relatives.
3. Select **Preview**. The second plan shows proposed plots, burials, reservations, protected stones, moves and usable capacity. Each grave requires two level adjacent blocks and a clear approach from the flower bed. The preview checks the immediate approach. Keep the route from the gate open too.
4. Choose **Return to world**. Outlines remain visible after closing the book. Use **Discard changes** in the building profile to compare with the current layout. Toggle **Graveyard plan** in Debug independently of building outlines.
5. Return to the graveyard profile, choose **Apply layout** and confirm. All affected burials and reservations move together. Reserved sites receive stones and flowers after the ceremony. If capacity falls short, all graves stay in place. Move damaged flower beds individually from the memorial page first. A new bed appears at the destination while structures and plants remain at the old location. The town rechecks the site before moving. Request another preview after any layout change or 6,000 ticks.

![Ground preview with one move and one reservation](../../assets/screenshots/grave-preview.png)

Look for plot numbers, stone and flower outlines, direction arrows, standing positions and aisle markings. Aim at a red outline or hover over a plot in the book for an explanation.

| Colour | Meaning |
| --- | --- |
| Green | Available |
| Light blue | Occupied or protected legacy stone |
| Yellow | Reserved |
| Orange | Proposed destination |
| Red | Obstructed by terrain, a tree, road, memorial, boundary or blocked approach |
| Purple | Hand-marked plot |

To place plots manually, open the graveyard with the [survey tool](../buildings/survey.md). On the fourth tab, right-click the ground beneath proposed stones, then save. Click a marker again to remove it. Mark up to 32 plots. As soon as one marker exists the town uses only marked plots. Set a common facing direction in the building profile. Plots without room for flowers and visitor access in that direction are skipped.

## Memorial designs

- **Single style** applies one model throughout the graveyard.
- **Mixed gravestones** lets you select allowed designs. Stone slab, oak, cross, pale stone, family and honorary designs have relative weights of 30, 15, 20, 20, 10 and 5. Immediate neighbours in a row are less likely to repeat.
- **By biography** uses the same allowed models. Spouses favour matching stones. Priests favour crosses, mayors and residents of level 10 or higher favour honorary stones, and married residents favour family stones. Excluded designs fall back to another allowed model.

Applying a layout sets the style for future funerals. Existing memorials retain their model, inscription, flowers, candles and care history. To change designs in place, preview and confirm **Update gravestones**. Personal designs chosen on memorial pages are protected and counted in the summary. Older saves may lack that selection history. Use **Protect this design** before a bulk update, or **Remove design protection** to allow changes again.

## Older graves and individual moves

Loaded graveyards match inscribed stones with family records by full name and day of death. A unique match is required. Single legacy stones, blank memorials and uncertain matches stay out of bulk moves and restyling. Right-click unmatched stones to inspect preserved details. Nearby structures and plants remain in place.

To spread out old stones, arrange rows or mark clear ground. Open each memorial page, select a graveyard and confirm **Move to a vacant plot**. The town verifies and places the new inscribed stone and flower bed before removing the old stone. Insufficient room or an unloaded original cancels the move.

Select a deceased resident in the family archive to locate their grave or place a memorial for someone who died before the graveyard existed. Changes require management rights and a ledger in hand inside town. Funeral reservations are protected during preparations.

## Funerals and remembrance

On death, the archive stores the resident, family links, death message and up to six memories. Relatives mourn and the town reserves a plot where possible. Check the calendar or notice board for the following day's funeral, normally 13:30–15:30.

A bell opens the ceremony. With a church, guests gather at the altar and proceed to the plot in small intervals. A relative can lead without a priest. Around halfway through, the memorial appears and guests face it and leave flowers. The archive survives a missed ceremony. A reserved funeral can finish when the graveyard loads again.

On the second day after death and each anniversary, close relatives try to visit during free time. Work, meals, sleep and events take priority. Friends and family may stop by on walks. Remembrance visits light candles. Flowers wilt after five unattended days and moss appears after fourteen. A visit renews the flowers. Repeat visits that day grant no extra mood bonus.

Up close the plaque shows a name and a profession icon where a contract exists. Right-click the stone or flowers for the portrait, dates, profession, level, family links and saved memories.

## Optional staff and parish aid

Churches and graveyards start with zero extra vacancies. Enable a church attendant and a groundskeeper through [staffing settings](../professions/hiring.md). Each earns a base two emeralds per full productive shift from town funds. Funerals work without either role.

Groundskeepers tend neglected graves. Attendants welcome visitors and bring food to people in need. A priest can cover food deliveries. Sunday attendance depends on residents' religious inclination.

Put donated emeralds in the church chest. Meals require a working kitchen, cook, reachable chest and prepared food for sale. A worker collects one available meal, pays from parish funds and delivers it personally. Hungry children have priority. Orphans qualify and mourners may receive a meal following a funeral. Each resident receives at most one meal daily.

The church profile shows withdrawals, remaining change, meal costs and portions issued. Withdrawals include other aid. Change stays with that church for later purchases. See [help with rent](../buildings/lodging.md#families-and-payment).

[All guides](../../README.md)
