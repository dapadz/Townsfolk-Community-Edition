package com.eli.townsfolk;

import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.Builder;
import net.neoforged.neoforge.common.ModConfigSpec.DoubleValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

/** Declares the common simulation settings and exposes the configured values to game logic. */
public final class TownsfolkConfig {
    public static final ModConfigSpec SPEC;
    public static final BooleanValue CONVERT_VILLAGERS;
    public static final BooleanValue CONVERT_VILLAGES;
    public static final BooleanValue PROTECT_TRADED_VILLAGERS;
    public static final BooleanValue CRIME;
    public static final IntValue VILLAGE_TICK_BUDGET;
    public static final BooleanValue OLD_AGE;
    public static final BooleanValue ILLNESS;
    public static final IntValue LIFESPAN;
    public static final IntValue DAILY_PENSION;
    private static final IntValue GUARD_HEALTH;

    /** Health points before vitality and veterancy bonuses. */
    public static int guardHealth() {
        try {
            return GUARD_HEALTH.get();
        } catch (IllegalStateException | NullPointerException notLoaded) {
            return 24;
        }
    }

    public static final IntValue SICK_PAY_PERCENT;
    public static final BooleanValue SICK_COVER;

    public static int sickPay() {
        try {
            return SICK_PAY_PERCENT.get();
        } catch (IllegalStateException | NullPointerException notLoaded) {
            return 60;
        }
    }

    public static boolean sickCover() {
        try {
            return SICK_COVER.get();
        } catch (IllegalStateException | NullPointerException notLoaded) {
            return true;
        }
    }

    public static int dailyPension() {
        try {
            return DAILY_PENSION.get();
        } catch (IllegalStateException | NullPointerException notLoaded) {
            return 100;
        }
    }

    public static final DoubleValue SADDLE_DROP;
    public static final BooleanValue RAIDS;
    public static final DoubleValue RAID_CHANCE;
    public static final IntValue RAID_MIN_POPULATION;
    public static final IntValue RAID_COOLDOWN;

    private static final java.util.Map<com.eli.townsfolk.entity.Profession, IntValue>
            SERVICE_RATES = new java.util.EnumMap<>(com.eli.townsfolk.entity.Profession.class);

    public static int serviceRate(com.eli.townsfolk.entity.Profession profession) {
        int fallback =
                switch (profession) {
                    case PHYSICIAN -> 500;
                    case JUDGE, NURSE, APOTHECARY, FIREFIGHTER -> 400;
                    case GUARD, JAILER, TEACHER, NANNY -> 300;
                    default -> 200;
                };
        try {
            return SERVICE_RATES.get(profession).get();
        } catch (IllegalStateException | NullPointerException e) {
            return fallback;
        }
    }

    private TownsfolkConfig() {}

    public static boolean oldAgeEnabled() {
        try {
            return OLD_AGE.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static double saddleDrop() {
        try {
            return SADDLE_DROP.get();
        } catch (IllegalStateException illegalStateException) {
            return 0.55;
        }
    }

    public static int lifespanDays() {
        try {
            return LIFESPAN.get();
        } catch (IllegalStateException illegalStateException) {
            return 300;
        }
    }

    public static boolean illnessEnabled() {
        try {
            return ILLNESS.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static boolean crimeEnabled() {
        try {
            return CRIME.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static boolean convertVillagers() {
        try {
            return CONVERT_VILLAGERS.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static boolean protectTraded() {
        try {
            return PROTECT_TRADED_VILLAGERS.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static boolean convertVillages() {
        try {
            return CONVERT_VILLAGES.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static boolean raidsEnabled() {
        try {
            return RAIDS.get();
        } catch (IllegalStateException illegalStateException) {
            return true;
        }
    }

    public static double raidChance() {
        try {
            return RAID_CHANCE.get();
        } catch (IllegalStateException illegalStateException) {
            return 0.04;
        }
    }

    public static int raidMinPopulation() {
        try {
            return RAID_MIN_POPULATION.get();
        } catch (IllegalStateException illegalStateException) {
            return 10;
        }
    }

    public static int raidCooldown() {
        try {
            return RAID_COOLDOWN.get();
        } catch (IllegalStateException illegalStateException) {
            return 7;
        }
    }

    public static int buildingsPerScan() {
        try {
            return VILLAGE_TICK_BUDGET.get();
        } catch (IllegalStateException illegalStateException) {
            return 3;
        }
    }

    static {
        Builder builder = new Builder();
        builder.push("world");
        CONVERT_VILLAGERS =
                builder.comment(
                                "Replace ordinary villagers with townsfolk as they load.",
                                "Turn this off to leave vanilla villagers - and other mods' villagers - alone.")
                        .define("convertVillagers", true);
        PROTECT_TRADED_VILLAGERS =
                builder.comment(
                                "Never replace a villager the player has already traded with or levelled up,",
                                "which includes most cured zombie villagers.")
                        .define("protectTradedVillagers", true);
        CONVERT_VILLAGES =
                builder.comment(
                                "Let the mod mark up and lightly rearrange naturally generated villages",
                                "(emblems above doors, a storehouse chest, guard posts).")
                        .define("convertVillages", true);
        builder.pop();
        builder.push("simulation");
        CRIME =
                builder.comment(
                                "Allow opportunistic theft, pickpocketing and assault. Hardship increases the risk.")
                        .define("crime", true);
        VILLAGE_TICK_BUDGET =
                builder.comment(
                                "How many buildings a village re-surveys in one pass. Lower is lighter",
                                "on the server and slower to notice a building you have just changed.")
                        .defineInRange("buildingsPerScan", 3, 1, 64);
        ILLNESS =
                builder.comment(
                                "Townsfolk fall ill and take to their beds. The priest and their",
                                "neighbours call on them; one nobody looks after may not recover.",
                                "Turn this off and nobody new falls ill.")
                        .define("illness", true);
        OLD_AGE =
                builder.comment(
                                "Townsfolk grow old and die, are buried in the graveyard, and leave",
                                "what they had to their family. Turn this off and nobody dies of age.")
                        .define("naturalDeath", true);
        LIFESPAN =
                builder.comment(
                                "Roughly how many days a townsperson lives. They begin to fail in the",
                                "last fifth of it, so the actual age at death varies either side.")
                        .defineInRange("lifespanDays", 300, 20, 10000);
        DAILY_PENSION =
                builder.comment("Daily pension in pennies, 100 pennies per emerald.")
                        .defineInRange("dailyPension", 100, 0, 100000);
        SICK_PAY_PERCENT =
                builder.comment(
                                "Maximum share of a missed shift funded by the town for severe illness.")
                        .defineInRange("sickPayPercent", 60, 0, 100);
        SICK_COVER =
                builder.comment(
                                "Allow available unemployed adults to cover a serious illness at supported workplaces.")
                        .define("temporarySickCover", true);
        SADDLE_DROP =
                builder.comment(
                                "How far a mounted townsperson is lowered into the saddle, in blocks.",
                                "Raise it if they ride along above the horse's back; lower it if their",
                                "legs sink into it.")
                        .defineInRange("saddleDrop", 0.55, -1.0, 1.5);
        builder.pop();
        builder.push("raids");
        RAIDS =
                builder.comment(
                                "Pillager raids on townsfolk villages, using Minecraft's own raid system.",
                                "With this on, townsfolk villages count as villages to the game, so a player",
                                "carrying Raid Omen can set one off as usual, and villages may also be raided",
                                "on their own now and then (see below). Turn it off and they are never raided.")
                        .define("enabled", true);
        RAID_CHANCE =
                builder.comment(
                                "Chance each evening that a raiding party comes for a village a player is in.",
                                "0 leaves raids to Raid Omen alone.")
                        .defineInRange("chancePerEvening", 0.04, 0.0, 1.0);
        RAID_MIN_POPULATION =
                builder.comment(
                                "Villages smaller than this are not worth a raiding party's trouble.")
                        .defineInRange("minimumPopulation", 10, 0, 1000);
        RAID_COOLDOWN =
                builder.comment(
                                "Days after a raid before the same village can be raided again on its own.")
                        .defineInRange("daysBetweenRaids", 7, 0, 1000);
        builder.pop();
        builder.push("watch");
        GUARD_HEALTH =
                builder.comment("Base HP of a guard before vitality and veterancy.")
                        .defineInRange("baseHealth", 24, 16, 80);
        builder.pop();
        builder.push("wages");
        for (var profession : com.eli.townsfolk.entity.Profession.values())
            if (com.eli.townsfolk.village.economy.VillagePayroll.service(profession))
                SERVICE_RATES.put(
                        profession,
                        builder.comment("Pennies per full useful shift; 100 pennies = one emerald.")
                                .defineInRange(
                                        profession == com.eli.townsfolk.entity.Profession.NURSE
                                                ? "doctor"
                                                : profession.key(),
                                        serviceRate(profession),
                                        0,
                                        100000));
        builder.pop();
        SPEC = builder.build();
    }
}
