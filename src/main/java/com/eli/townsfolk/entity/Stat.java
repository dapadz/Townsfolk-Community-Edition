package com.eli.townsfolk.entity;

import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;

/** Identifies the resident attributes used for skills and progression. */
public enum Stat {
    STRENGTH(
            Text.t("text.townsfolk.stat.strength.24d3e4"),
            Text.t("text.townsfolk.stat.harvest_yield_chopping_mining_speed_melee.1ea97d")),
    AGILITY(
            Text.t("text.townsfolk.stat.agility.0fc9a6"),
            Text.t("text.townsfolk.stat.walking_and_working_speed.fcc005")),
    INTELLIGENCE(
            Text.t("text.townsfolk.stat.intelligence.c698f9"),
            Text.t("text.townsfolk.stat.learning_speed_crafting_cooking_quality.d9a8a9")),
    CHARISMA(
            Text.t("text.townsfolk.stat.charisma.56c9a6"),
            Text.t("text.townsfolk.stat.trade_prices_tavern_tips_visitor_attractio.8458c1")),
    VITALITY(
            Text.t("text.townsfolk.stat.vitality.be320b"),
            Text.t("text.townsfolk.stat.max_health_hunger_resistance.053742")),
    LUCK(
            Text.t("text.townsfolk.stat.luck.1c295a"),
            Text.t("text.townsfolk.stat.rare_drops_fishing_treasure_ore_finds.5c979b"));

    public static final int MIN = 1;
    public static final int MAX = 20;
    public final Component displayName;
    public final Component description;

    Stat(Component displayName, Component description) {
        this.displayName = displayName;
        this.description = description;
    }

    public static int clamp(int count) {
        return Math.max(1, Math.min(20, count));
    }
}
