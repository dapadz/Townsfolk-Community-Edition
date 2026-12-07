# Town laws and court

[Handbook](../../README.md) · [Русский](law.ru.md)

![Selecting the town's legal code](../../assets/screenshots/laws.png)

Open **Village Ledger → Safety**. **Court** holds case records and jail capacity. **Laws** sets rules for the town. Changing laws or reviewing sentences requires management rights and the ledger in hand inside town.

**Open cases** on the safety overview leads to the court. You can also use **Policies** at the bottom of the ledger and follow **Town laws** or **Open cases** on the right.

## Find a case

Open **Safety → Court**. Use the filters above the case list or click a category count under **Court activity**.

| Filter | Cases shown |
| --- | --- |
| Active | All unresolved cases |
| Wanted | Investigations and wanted suspects. Names stay hidden until identification. |
| Court | Cases under review, pending owner decisions and scheduled public sentences |
| Sentences | Waiting for a cell, prison terms, life sentences and community service |
| Archive | Closed cases, including unsolved offences |

Each card shows the offence, day, place, stage and coordinates. Other details can include witnesses, searches, dog and patrol assistance, payments, release dates and remaining shifts. Click an identified resident's name to inspect their profile. On **Map → Watch**, hover over red flags to check incident locations.

The right panel shows occupied and total jail beds. Select a jail to inspect its building. **Laws** at the top opens the current code.

## Select a code

Open **Safety → Laws**, select **Code** above the offences, choose a preset and confirm. The panel on the right explains current rules, automatic execution and access to court.

| Offence | Lenient | Standard | Strict |
| --- | --- | --- | --- |
| Disorder | Warning | Fine | One service shift |
| Pickpocketing | Two service shifts | One day in prison | One day in prison |
| Theft from stores | Three service shifts | Two days | Two days |
| Assault | Two days | Two days | Two days |
| Murder | 30 days | Owner's verdict | Life sentence |
| Overdue debt after bank and court review | Seven-day extension | Two days | Two days |
| Automatic execution for repeat offences | Off | Off | On |

**Standard** is the default, including for towns without saved rules. To customise the code, click the penalty for an offence or toggle automatic execution below the list. Confirm each change.

- Pickpocketing and disorder allow a warning, fine, service or prison. Store theft allows a fine, service or prison. Assault allows a fine or prison.
- Debt allows an extension or prison. Murder allows owner review, 30 days, life imprisonment or exile.

Changes govern future decisions. Existing terms stand. Switching off automatic execution cancels pending automatic death sentences. Use **Court** to revise an individual sentence.

## From incident to sentence

1. **Incident.** During free time an adult may decide to steal. Personality, finances, employment, hunger, mood, sustained hardship and convictions affect the chance. Even prosperous towns carry some risk. The `crime` setting can disable new spontaneous offences.
2. **Loss.** A pickpocket must reach the victim. Food money and purchase reserves stay protected. Some thieves wait until evening if town funds are available. They may take up to six marked emeralds from stores. Household and church chests are protected even where zones overlap. Interrupted attempts can resume the same day.
3. **Investigation.** If witnesses cannot identify the thief, a foot patrol can inspect the scene once per day for three town days. Witnesses, a guard present at the theft and a [watch dog](defense.md) at the search improve the chances. Unsolved cases enter the archive without charges.
4. **Arrest.** One guard escorts each identified suspect. A judge needs an equipped court with a lectern, chest and seat. Town hall handles cases when the court is unavailable.
5. **Payment.** The court compensates the victim or town first, then collects the fine. Prison for theft or assault can carry a monetary penalty. Warnings and service in place of fines still require restitution. Unpaid amounts can be collected from future income while the case remains in the 48-entry archive, preserving food money.

Without a jail, theft, assault and disorder receive fines in place of custody. When beds are full, waiting for a cell earns no time served.

Debt cases require an ability-to-pay check. Poverty alone cannot trigger an arrest. Extensions and pardons leave the original [bank debt](../economy/bank.md) intact. The court adds no second debt.

## Review a verdict

Open **Safety → Court → Active**, find the case and select **Review verdict**. Read the available options and confirm your choice. A sentence may be changed once. A pardon remains possible until closure.

The resident must be loaded and the investigation, search and initial hearing complete. Archived cases are closed. The menu lists decisions allowed at this stage for this offence.

Community service requires 200 uninterrupted ticks at the square or gathering point. One unpaid shift counts per day. Nearby residents gain mood.

Under the standard code the owner has 11 town days to decide a murder case. After that, the court assigns 30 days in prison. Pending owner decisions may allow a pardon, 30 days, life, exile or public execution. Exile requires no spouse, dependent minors, loan, savings, unfinished delivery or retinue membership. Ineligible automatic exiles go to owner review. An exiled resident walks out and cannot be rehired with emeralds before leaving.

**Debt sentences never count towards repeat criminal terms.** Automatic execution requires the rule to be enabled and at least six completed criminal terms. Fines, pardons and service do not count. Time waiting, escaped or unloaded earns no prison credit. Older lifetime totals remain separate. Unclassified historical terms do not increase the criminal count.

[Watch patrols](guards.md) · [Watch dogs](defense.md) · [Bank](../economy/bank.md)

[All guides](../../README.md)
