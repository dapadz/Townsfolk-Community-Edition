package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;

/** Maps a resident's current concern to the thought bubble shown to players. */
public enum Thought {
    NONE("", Component.empty()),
    HUNGRY("hungry", Text.t("text.townsfolk.thought.hungry_and_cannot_find_food.13d272")),
    HURT("hurt", Text.t("text.townsfolk.thought.wounded.e9496d")),
    SICK("sick", Text.t("text.townsfolk.thought.taken_ill.e6916d")),
    MOURNING("mourning", Text.t("text.townsfolk.thought.grieving.7b9a69")),
    NO_BED(
            "no_bed",
            Text.t("text.townsfolk.thought.needs_a_bed_but_cannot_find_or_reach_one.5e8039")),
    NEEDS_TOOL(
            "needs_tool",
            Text.t("text.townsfolk.thought.needs_a_tool_and_none_can_be_made.3722c9")),
    NO_WORKPLACE("no_workplace", Text.t("text.townsfolk.thought.has_nowhere_to_work.b0854c")),
    OVERCROWDED("overcrowded", Text.t("text.townsfolk.thought.too_many_people_in_here.0bb8b0")),
    UNHAPPY("unhappy", Text.t("text.townsfolk.thought.thoroughly_fed_up.cb13b1")),
    INSOMNIA(
            "insomnia", Text.t("text.townsfolk.thought.woken_by_something_out_in_the_dark.d26ca0")),
    WANTS_TAVERN(
            "wants_tavern",
            Text.t("text.townsfolk.thought.wishes_the_village_had_a_tavern.df2831")),
    UNPAID("unpaid", Text.t("text.townsfolk.thought.worked_and_was_not_paid_for_it.19442f")),
    BROKE("broke", Text.t("text.townsfolk.thought.cannot_afford_what_they_need.cdaf36")),
    NO_WORK("no_work", Text.t("text.townsfolk.thought.nothing_to_do.0b049b")),
    APPRENTICE("apprentice", Text.t("text.townsfolk.thought.learning_a_trade.6ec516")),
    BLESSED("blessed", Text.t("text.townsfolk.thought.blessed.f97533")),
    NEEDS_SADDLE("needs_saddle", Text.t("village.thought.needs_saddle")),
    NEEDS_RATIONS("needs_rations", Text.t("village.thought.needs_rations")),
    NEEDS_TORCHES("needs_torches", Text.t("village.thought.needs_torches"));

    public final String key;
    public final Component description;

    Thought(String key, Component description) {
        this.key = key;
        this.description = description;
    }

    // Ordinals are sent over the wire. Append new requests without demoting them below idle
    // thoughts.
    int priority() {
        return switch (this) {
            case NEEDS_SADDLE, NEEDS_RATIONS, NEEDS_TORCHES -> NEEDS_TOOL.ordinal();
            default -> ordinal();
        };
    }

    private static final Thought[] BY_ID = values();

    public static Thought byOrdinal(int id) {
        return id >= 0 && id < BY_ID.length ? BY_ID[id] : NONE;
    }
}
