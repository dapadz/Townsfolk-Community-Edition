# Town guards and patrols

[Handbook](../../README.md) · [Русский](guards.ru.md)

![Route editor with numbered stops](../../assets/screenshots/watch.png)

Open **Village Ledger → Safety**. To issue orders or save routes, hold the ledger inside the town with management rights.

| Page | Use it to |
| --- | --- |
| Overview | Check coverage, guards on duty, threats, open cases and unpaid wages. |
| Guards | Assign roles, routes and dogs. Inspect equipment and health. |
| Patrols | Edit shared routes and check street access. |
| Defenders | [Order dogs or golems](defense.md) and assign golem posts. |
| Supplies | Find [equipment, arrows, meals and meat](defense.md) in town stores. |
| Court | Inspect [cases](law.md), investigations, sentences and jail capacity. |
| Laws | Choose a [legal code](law.md) and penalties. |

## Organise the watch

[Mark barracks](../buildings/survey.md) with an accessible bed per guard. [Hire](../professions/hiring.md) at least two for round-the-clock cover. A third guard adds evening relief and helps cover days off. Check shifts on the calendar. The most experienced guard of level two or higher becomes captain.

Provide a weaponsmith's workshop, an armoury with storage and money in the treasury. The weaponsmith delivers gear to the armoury. Guards collect it and return replaced items. Shields and spare weapons wear out too. A guard kitchen supplies meals.

## Assign patrols by shift

Open **Safety → Guards → Town watch** to preview the current roster. Anyone who can read the ledger can inspect it. With management rights, select **Assign patrols** to turn on automatic assignments for this town. The option starts off.

The watch follows the working schedule, including days off and cover. Manual routes and districts take priority during their shifts. Available day and night guards cover loaded posts first, then public venues and neighbourhoods. Evening relief focuses on busy streets. Surplus guards choose streets on their own.

**Stop automatic assignments** returns the watch to individual patrol decisions. Saved routes, personal stops and shifts remain in place.

## Configure a guard

Select a name under **Guards**, or open **Residents → Guard details**. The centre shows health, duty status and current shift. **Resident profile** opens the full record. Check equipped items, arrows and satiety on the right.

| Role | Equipment and duties |
| --- | --- |
| Generalist | Uses available weapons and can ride. |
| Swordsman | Sword and shield. Blocks between attacks and when closing on archers. |
| Spearman | Spear and shield. Can strike from three blocks away with clear sight. |
| Archer | Bow or crossbow, up to 48 arrows and a backup sword for close combat. |
| Rider | Spear, shield and a mount from the stable. Needs a saddle. |
| Dog handler | Sword and shield. Has priority in automatic dog assignments. |

Roles determine supply requests. Stock the armoury or arrange production. Mounted patrols can be toggled separately. Changing to Rider or Generalist enables riding by default. A guard may continue on foot through narrow streets.

**Route shift** chooses when the order applies. Choose all shifts, day, night or relief. Other shifts use automatic patrols. The work schedule stays unchanged. Set the wait at each stop to 1–30 seconds at 20 ticks per second.

## Create and assign a shared route

1. Open **Safety → Patrols**, or choose **Route editor** from the safety overview.
2. Select **Create route**. Enter a unique name up to 32 characters. Names are case-insensitive. A town can store 64 shared routes.
3. Left-click an open street. For each additional point select **+ Stop**, then click the location. One point makes a fixed post. Two to sixteen distinct points form a loop, including the return to the first stop.
4. Choose **Shift** on the right. Select **Check** and wait for **Route checked**. Moving stops also triggers a check.
5. Select **Save route** and wait for **Route saved**. An asterisk marks unsaved edits.
6. Under **Guards → Guard details → Route**, choose the saved name for each assigned guard. **Show route** returns to the editor.

Newly saved routes start without assignments. Assigning a route copies its stops and shift to the guard. Saving further changes updates both for every assigned guard. Roles, waiting times, riding and training remain individual.

To delete a route, assign its guards another route or **Automatic**, then select **Delete** and confirm. If another player has changed the plan, reopen the latest version and review your changes.

### Editor controls

- Zoom with the wheel or **−** and **+**. Drag open ground to pan. **Fit** brings the whole plan into view. **Labels** toggles building names.
- Select a numbered pin or the coordinates in the list. The chosen stop and the verified leg approaching it appear in turquoise. Gold dashes follow the remaining checked streets.
- Drag a pin or use **Move** and choose a new location. Right-click the map or press **Esc** to cancel placement. **↑** and **↓** reorder stops. **×** removes a stop.
- **Ctrl+Z** undoes a draft edit. **Ctrl+Y** or **Ctrl+Shift+Z** redoes it. The editor keeps up to 48 changes and clears history on save. Save your work before closing the ledger.

### When a check fails

Choose safe dry ground under open sky in a loaded part of town. Interiors, rooftops, doorways, farmland and dangerous surfaces are excluded. The editor searches within 16 vertical blocks of town hall level for the first stop, then around the selected stop's elevation.

Adjacent stops may be at most 96 blocks apart in a straight line. The search allows 160 street steps per leg. A red number marks an invalid stop or the start of a blocked leg. Check the return leg too. Add intermediate stops, clear obstacles or load the area and check again. Mounted travel can require extra clearance.

## Personal routes and automatic patrols

For an individual order, open **Map → Watch** and select a guard. A shared assignment displays links to the guard and route editor. Switch **Route** to **Automatic** in the guard's profile before setting personal points.

- Right-click the town map to append a stop immediately. Numbered markers show their order. The editor shows verified street segments.
- Shift-right-click with no stops to set a priority district. The guard picks reachable streets around that centre.
- The selected floor supplies the starting elevation. With all floors visible, the search starts at the guard's height. For differences over 16 blocks, choose a suitable floor.
- **Undo point** removes the last stop. **Reset route** clears personal points and the priority district while retaining the role.

Personal stops belong to the guard. Use **Show route** to open them as a draft, **Rename** to give it a name, then save it to the shared list. Assign the saved route in the guard's profile to follow shared changes.

Without orders, guards claim a vacant post or choose a nearby district. They favour connected roads, recent trouble spots and missed streets. Evening relief focuses on the square and public venues. Patrols stay outside. Guards can descend to leave barracks and enter buildings for emergencies, escorts, supplies or treatment.

## Alarms, recovery and training

A bell sounds when residents come under attack or guards detect a monster. Nearby patrols receive alarms within 48 blocks. Once two guards respond, others keep their posts unless they spot the enemy themselves. Guards engage creepers at range. Archers wait for allies to clear the line of fire.

At 40% health or below guards withdraw to a hospital, barracks or shelter. They normally return at 80%. Severe hunger, prolonged delays or illness also involve [health and food rules](../society/health.md).

Enable **Training** and place an armour stand or, for archers, a target within eight horizontal blocks of the outside of the barracks entrance. A session gives 12 experience once per game day. An on-duty captain within 12 blocks halves training time. Alarms interrupt practice. Target practice uses no arrows.

## Find gaps in coverage

Select the mini-map or threats card on **Overview** to open the map with **Watch** enabled. Green marks patrol visits in the past 24,000 ticks. Red marks monster encounters. A bell marks an active alarm. An **!** at an entrance means no visits in its 8 × 8 cell or neighbouring cells during that period. Check night staffing and adjust a route.

The captain reports the previous day, or the current partial day before the first full report. Follow alerts to cases, vacancies or supplies. The bottom shows wage arrears and a link to the economy.

## Follow one patrol in the world

Open **Safety → Trace in world**, **Guards → World display**, or **Debug → Watch patrols, points and paths → Display**. You need management or debug access. Select a guard with the arrows or choose **Nearest active patrol**, then **Return to world**.

![Select a guard and individual display options](../../assets/screenshots/watch-settings.png)

The readout shows one guard's name, route or activity, current stop and distance. A guard performing another task may have no active patrol.

| Option | Effect |
| --- | --- |
| Path to target | A solid turquoise line with arrows follows the guard's current path. |
| Waypoint numbers | The current stop is turquoise. A red cross marks a blocked stop. Other stops keep their saved numbers. |
| Planned street route | Gold dashes show verified legs. The plan fills in as the server checks each leg. |
| Obstacle marker | A red box marks a skipped stop. The readout explains blocked ground, indoor locations, unloaded areas and inaccessible streets or mounted paths. |
| Coordinates | Adds target and problem coordinates. |
| Compact readout | Hides distance. |
| Place readout at the bottom | Moves the card towards the lower edge. |

![Planned loop and actual path at a junction](../../assets/screenshots/patrol-plan.png)

Here the gold plan circles the square. The guard is still approaching stop one along the turquoise line through the centre.

Numbers appear within 40 blocks of the camera, markers and obstacles within 52, lines within 64. Approach distant sections to inspect them. Observation uses loaded areas only. Display choices affect your own view.

**Reset** leaves the path, numbers and obstacle marker on. **Hide patrol** switches off patrol observation while preserving other debug layers.

[All guides](../../README.md)
