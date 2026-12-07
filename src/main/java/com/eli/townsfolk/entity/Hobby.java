package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.BuildingType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/** Describes personal interests used to select leisure activities. */
public enum Hobby {
    ANGLING(
            Text.t("text.townsfolk.hobby.angling.d1f737"),
            BuildingType.DOCK,
            Text.t("text.townsfolk.hobby.sits_at_the_water_with_a_line_out.a0321e")),
    GARDENING(
            Text.t("text.townsfolk.hobby.gardening.cc15a8"),
            BuildingType.FARM,
            Text.t("text.townsfolk.hobby.fusses_over_the_rows_long_after_the_farmer.5117ea")),
    READING(
            Text.t("text.townsfolk.hobby.reading.cffa2a"),
            BuildingType.LIBRARY,
            Text.t("text.townsfolk.hobby.reads_anything_that_will_hold_still.1b703b")),
    MUSIC(
            Text.t("text.townsfolk.hobby.music.131260"),
            BuildingType.TAVERN,
            Text.t("text.townsfolk.hobby.sings_along_badly_and_does_not_care.aca7de")),
    COOKING(
            Text.t("text.townsfolk.hobby.cooking.adc075"),
            BuildingType.KITCHEN,
            Text.t("text.townsfolk.hobby.tries_things_on_the_neighbours.0484c7")),
    ANIMALS(
            Text.t("text.townsfolk.hobby.animals.1780ec"),
            BuildingType.PET_PASTURE,
            Text.t("text.townsfolk.hobby.would_talk_to_the_sheep_if_they_answered.ddff9c")),
    WOODWORK(
            Text.t("text.townsfolk.hobby.woodwork.c31a06"),
            BuildingType.LUMBERYARD,
            Text.t("text.townsfolk.hobby.whittles_constantly.785bd0")),
    WALKING(
            Text.t("text.townsfolk.hobby.walking.67f294"),
            null,
            Text.t("text.townsfolk.hobby.walks_the_bounds_of_the_parish_for_the_ple.ab4285")),
    GOSSIP(
            Text.t("text.townsfolk.hobby.gossip.3bc02c"),
            null,
            Text.t("text.townsfolk.hobby.knows_everything_about_everyone_usually_fi.55d6c0"));

    public final Component displayName;
    public final @Nullable BuildingType place;
    public final Component blurb;

    Hobby(Component displayName, @Nullable BuildingType place, Component blurb) {
        this.displayName = displayName;
        this.place = place;
        this.blurb = blurb;
    }

    public String key() {
        return this.name().toLowerCase();
    }

    public static Hobby byKey(String text) {
        for (Hobby hobby : values()) {
            if (hobby.key().equals(text)) {
                return hobby;
            }
        }

        return WALKING;
    }

    public static Hobby random(RandomSource random) {
        return values()[random.nextInt(values().length)];
    }
}
