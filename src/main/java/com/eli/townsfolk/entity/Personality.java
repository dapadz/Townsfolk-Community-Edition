package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

/** Defines resident character traits used by social and behavioral rules. */
public enum Personality {
    CHEERFUL(
            Text.t("text.townsfolk.personality.cheerful.e82fd8"),
            Text.t("text.townsfolk.personality.takes_most_things_well_and_is_good_company.2a20d8"),
            1.0F,
            0.25F,
            1.0F,
            6,
            1.0F),
    GRUMPY(
            Text.t("text.townsfolk.personality.grumpy.896b55"),
            Text.t("text.townsfolk.personality.complains_and_means_it.d6d1ef"),
            1.0F,
            -0.25F,
            0.8F,
            -6,
            1.0F),
    SHY(
            Text.t("text.townsfolk.personality.shy.1327f7"),
            Text.t("text.townsfolk.personality.would_rather_be_at_home_than_in_a_crowd.2e920c"),
            1.0F,
            -0.3F,
            1.0F,
            0,
            1.0F),
    BOLD(
            Text.t("text.townsfolk.personality.bold.19e074"),
            Text.t("text.townsfolk.personality.first_in_last_out_never_stands_at_the_back.85ebd4"),
            1.0F,
            0.3F,
            1.0F,
            2,
            1.1F),
    GENEROUS(
            Text.t("text.townsfolk.personality.generous.638d74"),
            Text.t("text.townsfolk.personality.gives_more_than_can_really_be_spared.ee58d6"),
            1.0F,
            0.1F,
            2.0F,
            4,
            1.0F),
    THRIFTY(
            Text.t("text.townsfolk.personality.thrifty.3c4d87"),
            Text.t("text.townsfolk.personality.counts_every_emerald_twice.30bd17"),
            1.05F,
            0.0F,
            0.4F,
            0,
            0.8F),
    CURIOUS(
            Text.t("text.townsfolk.personality.curious.a0fea5"),
            Text.t("text.townsfolk.personality.always_reading_always_asking.6be1df"),
            1.0F,
            0.05F,
            1.0F,
            2,
            1.0F),
    DILIGENT(
            Text.t("text.townsfolk.personality.diligent.917706"),
            Text.t("text.townsfolk.personality.works_steadily_and_finishes_what_is_starte.76c0de"),
            1.2F,
            0.0F,
            1.0F,
            0,
            1.0F),
    IDLE(
            Text.t("text.townsfolk.personality.easy_going.6290c6"),
            Text.t("text.townsfolk.personality.in_no_particular_hurry_about_anything.f7ebed"),
            0.82F,
            0.15F,
            0.8F,
            2,
            1.1F),
    DEVOUT(
            Text.t("text.townsfolk.personality.devout.21075b"),
            Text.t("text.townsfolk.personality.at_the_church_whether_or_not_it_is_sunday.ea65e4"),
            1.0F,
            0.0F,
            2.5F,
            3,
            0.9F);

    public final Component displayName;
    public final Component blurb;
    public final float workSpeed;
    public final float sociability;
    public final float generosity;
    public final int moodDrift;
    public final float indulgence;

    Personality(
            Component displayName,
            Component blurb,
            float workSpeed,
            float sociability,
            float generosity,
            int moodDrift,
            float indulgence) {
        this.displayName = displayName;
        this.blurb = blurb;
        this.workSpeed = workSpeed;
        this.sociability = sociability;
        this.generosity = generosity;
        this.moodDrift = moodDrift;
        this.indulgence = indulgence;
    }

    public String key() {
        return this.name().toLowerCase();
    }

    public static Personality byKey(String text) {
        for (Personality personality : values()) {
            if (personality.key().equals(text)) {
                return personality;
            }
        }

        return CHEERFUL;
    }

    public static Personality random(RandomSource random) {
        return values()[random.nextInt(values().length)];
    }
}
