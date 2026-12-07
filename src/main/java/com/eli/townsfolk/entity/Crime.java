package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;

/**
 * Stable case types. Amounts are hundredths of an emerald and base custody is measured in village
 * days. The local code selects which penalties apply.
 */
public enum Crime {
    NONE(Text.t("text.townsfolk.crime.nothing.0feca7"), 0, 0, 0),
    PICKPOCKET(Text.t("text.townsfolk.crime.pickpocketing.3a145d"), 200, 1, 12),
    THEFT(Text.t("text.townsfolk.crime.theft_from_the_town_stores.be6f4a"), 400, 2, 25),
    MURDER(Text.t("text.townsfolk.crime.murder.dfb04e"), 0, 6, 100),
    ASSAULT(Text.t("village.justice.assault"), 300, 2, 45),
    DISORDER(Text.t("village.justice.disorder"), 100, 0, 5),
    DEBT(Text.t("village.justice.debt"), 0, 2, 6);

    public final Component displayName;
    public final int fine;
    public final int jailDays;
    public final int severity;

    Crime(Component displayName, int fine, int jailDays, int severity) {
        this.displayName = displayName;
        this.fine = fine;
        this.jailDays = jailDays;
        this.severity = severity;
    }

    public boolean isCapital() {
        return this == MURDER;
    }

    public String key() {
        return this.name().toLowerCase(java.util.Locale.ROOT);
    }

    public static Crime byKey(String key) {
        for (Crime crime : values()) {
            if (crime.key().equals(key)) {
                return crime;
            }
        }

        return NONE;
    }
}
