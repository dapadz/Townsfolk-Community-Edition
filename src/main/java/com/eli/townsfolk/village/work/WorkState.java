package com.eli.townsfolk.village.work;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Describes a resident's current task or the reason work is blocked. */
public enum WorkState {
    IDLE(false),
    WORK(false),
    TRAVEL(false),
    DUTY(false),
    REST(false),
    SEARCH(false),
    NO_TOOL(true),
    SUPPLIES(true),
    BLOCKED(true),
    NO_WORKPLACE(true),
    UNLOADED(true),
    BUSY(true),
    EXHAUSTED(true),
    DANGER(true),
    NO_BED(true);
    public final boolean problem;

    WorkState(boolean problem) {
        this.problem = problem;
    }

    public Component label() {
        return Component.translatable(
                "village.upgrade.state." + name().toLowerCase(java.util.Locale.ROOT));
    }

    public static WorkState message(Component text) {
        if (!(text.getContents() instanceof TranslatableContents t)) return IDLE;
        if (t.getKey().startsWith("village.upgrade.state.")) {
            for (WorkState state : values()) if (state.label().equals(text)) return state;
        }
        if (t.getKey().startsWith("village.drink."))
            return switch (t.getKey()) {
                case "village.drink.fermenting", "village.drink.brewing", "village.drink.drying" ->
                        SEARCH;
                default -> SUPPLIES;
            };
        return switch (t.getKey()) {
            case "village.library.choose" -> SEARCH;
            case "village.library.reading",
                    "village.leave.visit",
                    "village.leave.accompany",
                    "village.leave.recovery",
                    "village.leave.grandchild" ->
                    REST;
            case "village.hiring.walking",
                    "village.work.guard_patrol",
                    "village.economy.food_credit",
                    "village.economy.food_pickup",
                    "village.home.unloading",
                    "village.home.restock",
                    "village.church.donating" ->
                    TRAVEL;
            case "village.work.guard_watch" -> DUTY;
            case "village.work.farm_harvest_only",
                    "village.work.farm_choose",
                    "village.work.farm_paused",
                    "village.work.farm_wrong_soil",
                    "village.harvest.growing",
                    "village.harvest.stocked",
                    "village.work.farm_growing",
                    "village.work.farm_no_plots",
                    "village.work.farm_unsupported",
                    "village.work.rerouting" ->
                    SEARCH;
            case "village.work.farm_reserved", "village.economy.stock_full" -> BUSY;
            case "village.work.farm_seeds",
                    "village.economy.awaiting_supply",
                    "village.economy.needs_chest" ->
                    SUPPLIES;
            case "text.townsfolk.abstractworkgoal.looking_for_work.9f15b8" -> SEARCH;
            case "text.townsfolk.abstractworkgoal.no_s_in_the_village.7c7c70" -> NO_WORKPLACE;
            case "text.townsfolk.abstractworkgoal.nothing_to_do_right_now.84bf56" -> SEARCH;
            case "text.townsfolk.abstractworkgoal.working_without_a_s.cf2687",
                    "text.townsfolk.crafttoolsgoal.needs_a_s_no_materials.d4af60",
                    "text.townsfolk.crafttoolsgoal.needs_a_s_no_storehouse.ca2f33" ->
                    NO_TOOL;
            case "text.townsfolk.artistworkgoal.nothing_to_make_anything_from.a1b26d" -> SEARCH;
            case "text.townsfolk.enchanterworkgoal.nothing_to_enchant_and_no_lapis.7bd434" ->
                    SEARCH;
            case "text.townsfolk.farmerworkgoal.nothing_to_harvest_and_no_seeds_in_storage.5463c6" ->
                    SEARCH;
            case "text.townsfolk.lumberjackworkgoal.looking_for_a_grown_tree.89fbdf" -> SEARCH;
            case "text.townsfolk.lumberjackworkgoal.no_grown_trees_left_around_the_village.fa0fb4" ->
                    SEARCH;
            case "text.townsfolk.minerworkgoal.no_shaft_to_work.c36953" -> NO_WORKPLACE;
            case "text.townsfolk.services.dancing" -> WORK;
            case "text.townsfolk.services.escorting" -> WORK;
            case "text.townsfolk.services.fire" -> WORK;
            case "text.townsfolk.services.no_building" -> NO_WORKPLACE;
            case "text.townsfolk.services.no_supplies" -> SUPPLIES;
            case "text.townsfolk.services.no_water" -> SUPPLIES;
            case "text.townsfolk.services.treating",
                    "village.health.examine",
                    "village.health.rounds" ->
                    WORK;
            case "village.health.visit", "village.health.checkup", "village.health.outpatient" ->
                    TRAVEL;
            case "village.health.wait" -> REST;
            case "text.townsfolk.services.working" -> WORK;
            case "village.animals.wait" -> DUTY;
            case "village.animals.to_shop", "village.animals.to_farm", "village.animals.return" ->
                    TRAVEL;
            case "village.animals.breed",
                    "village.animals.order",
                    "village.animals.tend",
                    "village.animals.work" ->
                    WORK;
            case "village.animals.storage" -> BUSY;
            case "village.animals.feed",
                    "village.animals.no_sale",
                    "village.animals.pair",
                    "village.animals.buy",
                    "village.care.water",
                    "village.care.feed",
                    "text.townsfolk.services.equipment" ->
                    SUPPLIES;
            case "text.townsfolk.sleepgoal.cannot_reach_their_bed.6c916f" -> BLOCKED;
            case "village.sleep.going_home" -> TRAVEL;
            case "village.sleep.bed_missing",
                    "village.upgrade.no_bed",
                    "village.upgrade.no_barracks" ->
                    NO_BED;
            case "village.sleep.bed_occupied" -> BUSY;
            case "village.upgrade.blocked",
                    "text.townsfolk.minerworkgoal.the_shaft_has_struck_something_no_pickaxe.3c58bd" ->
                    BLOCKED;
            case "text.townsfolk.minerworkgoal.another_miner_is_working_this_shaft.52256f" -> BUSY;
            case "text.townsfolk.minerworkgoal.the_shaft_is_worked_out_it_needs_blessing.259658",
                    "text.townsfolk.minerworkgoal.the_shaft_has_come_out_into_the_open.7391d8" ->
                    EXHAUSTED;
            case "village.upgrade.mine_fluid" -> DANGER;
            case "village.upgrade.unloaded_home" -> UNLOADED;
            case "village.upgrade.unloaded_work" -> UNLOADED;
            default -> IDLE;
        };
    }
}
