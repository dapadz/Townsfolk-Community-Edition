# Everyday town life

[Handbook](../../README.md) · [Русский](city-life.ru.md)

![A request on the town noticeboard.](../../assets/screenshots/gazette.png)

## Talk to a resident

Open **Talk** in a resident’s profile and stay within 10 blocks to ask questions. Choose a greeting or ask for local news. **More questions** opens topics about work, family and favourite places. A retiree can talk about a former trade. The conversation keeps the last 12 exchanges while the profile is open. Your questions and the resident’s replies are labelled separately.

Use **Nearby talk** on the left to cycle between text, icons and off for this session. With text enabled, the nearest visible conversation within 16 blocks shows the speaker’s name and words. Other conversations show an ellipsis. This setting affects your view only.

## Library

[Mark one enclosed reading room](../buildings/survey.md) with accessible bookshelves. Ordinary shelves or chiseled shelves containing books work. Open **Village Ledger → Buildings → Library** to inspect hours, attendance and free seats. The room opens from 08:00 to 21:00 by default. Matching opening and closing times allow all-day access. Children can visit after lessons. Work and sleep schedules remain in effect.

Readers choose a book at a shelf and find a chair or read standing if seats are full. They may choose a second book during the visit. Shelf contents and held items stay in place. Time spent reading improves mood and gradually builds intelligence. Travel time is excluded.

| Intelligence | Base chance of choosing the library during a leisure check |
| --- | --- |
| 1–5 | 4% |
| 6–10 | 16% |
| 11–15 | 40% |
| 16–20 | 72% |

Reading interest, personality, profession, rain and familiarity also affect the choice. Children may join a reading parent. Nearby seated readers gain friendship. School and the work of writers, scholars and enchanters follow their own routines. Readers need no librarian. Libraries open no vacancies by default, retain existing staff and can hire a scholar through **Vacancies**.

![Retirees reading in the library](../../assets/screenshots/library.png)

## Retirees

Each resident keeps one of four outfits for their sex across reloads. Some wear glasses, hats or carry a cane. A previous profession recorded in pension records appears on the profile and badge. Retired craftspeople may continue to mentor. Older residents often rest in parks, visit grandchildren, read with them and attend preventive checkups.

## Bathhouse

Provide a filled cauldron or water source inside the bathhouse, with free standing room or chairs. Visitors change on reaching their place and wear ordinary clothes on approach, after interruptions and on the way home. Attendants keep their uniform on duty. Robes overlay the resident's appearance without using inventory slots. See [service fees](../economy/economy.md#service-charges).

![Two bathhouse outfits](../../assets/screenshots/bath.png)

## Sick leave and family support

Relatives can visit at home or in hospital. A parent can accompany a sick child. Visitors hand over food or a flower from their own supplies, or read at the bedside. Residents recovering from illness may take short walks in a nearby park.

Sick pay comes from uncommitted treasury funds. With `sickPayPercent = 60`, a full missed shift pays up to 30% for mild illness or recovery, 45% for moderate illness and 60% for severe illness. Jobs without municipal wages use a baseline of two emeralds per shift. Off-shift sleep and days outside simulation earn no pay. An empty treasury skips payment for that interval. Set treatment charges separately at the [hospital](../society/health.md).

For moderate or severe illness with no healthy colleague on site, the town can recruit an unemployed adult. It checks skills, workplace availability and funds for a public shift. Temporary staff follow normal job rules and become available again when sick leave ends. The absent worker keeps their home, possessions and assignment.

Cover is available for farmers, bakers, cooks, millers, gardeners, guard cooks, bath attendants, stable hands, church attendants, cemetery keepers and nannies. Guards and emergency services keep their existing duty arrangements. Disable automatic replacements with `temporarySickCover`. Both settings are near the pension setting.

[All guides](../../README.md)
