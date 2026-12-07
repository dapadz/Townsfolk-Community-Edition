package com.eli.townsfolk.village;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.VillageEconomy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Builds the localized overview of housing, occupations, food, taxes and standing. */
final class VillageReport {
    private VillageReport() {}

    static List<Component> report(Village village, ServerLevel level) {
        var lines = new ArrayList<Component>();
        lines.add(
                Text.literal("=== " + village.name + " ===")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        lines.add(
                Text.literal(
                                Text.t(
                                        "text.townsfolk.village.residents_s_houses_s_s_barracks_s_s_happin.948cda",
                                        village.residentsCache.size(),
                                        (village.houseBeds() - village.freeHouseBeds()),
                                        village.houseBeds(),
                                        (village.barrackBeds() - village.freeBarrackBeds()),
                                        village.barrackBeds(),
                                        village.averageHappiness()))
                        .withStyle(ChatFormatting.YELLOW));
        EnumMap<BuildingType, Integer> buildingCounts = new EnumMap<>(BuildingType.class);

        for (Building building : village.buildings.values()) {
            buildingCounts.merge(building.type, 1, Integer::sum);
        }

        List<Component> buildings = new ArrayList<>();
        for (Entry<BuildingType, Integer> entry : buildingCounts.entrySet())
            buildings.add(
                    Text.t(
                            "text.townsfolk.items.count",
                            entry.getValue(),
                            entry.getKey().displayName));
        lines.add(
                Text.t("text.townsfolk.report.buildings", Text.list(buildings))
                        .withStyle(ChatFormatting.AQUA));
        EnumMap<Profession, Integer> professions = new EnumMap<>(Profession.class);
        for (TownsfolkEntity resident : village.residentsCache)
            professions.merge(resident.getProfession(), 1, Integer::sum);
        List<Component> jobs = new ArrayList<>();
        for (Entry<Profession, Integer> entry : professions.entrySet())
            jobs.add(
                    Text.t(
                            "text.townsfolk.items.count",
                            entry.getValue(),
                            entry.getKey().displayName));
        lines.add(
                Text.t("text.townsfolk.report.professions", Text.list(jobs))
                        .withStyle(ChatFormatting.GREEN));
        int count =
                village.countForSale(
                        level, stack -> stack.getItem().components().has(DataComponents.FOOD));
        lines.add(
                Text.literal(
                                Text.t(
                                        "text.townsfolk.village.food_in_storage_s_storage_chests_s_emerald.9878a8",
                                        count,
                                        village.storageContainers().size(),
                                        village.emeraldsEarned))
                        .withStyle(ChatFormatting.GRAY));
        lines.add(
                Text.literal(
                                Text.t(
                                        "text.townsfolk.village.tax_s_per_worker_day_treasury_banked_s_hou.f11cdc",
                                        VillageEconomy.taxPercent(village.taxRate),
                                        Economy.toEmeralds(village.coffers),
                                        village.workStart,
                                        village.workEnd))
                        .withStyle(ChatFormatting.GRAY));
        lines.add(
                Text.literal(
                                Text.t(
                                        "text.townsfolk.village.standing_s_s_s_of_the_usual_visitors.5cc470",
                                        village.standingName(),
                                        (village.notoriety > 0
                                                ? Text.t(
                                                        "text.townsfolk.village.ill_repute_s_100.d99bd4",
                                                        village.notoriety)
                                                : ""),
                                        Math.round(village.welcomeFactor() * 100.0)))
                        .withStyle(
                                village.notoriety > 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
        return lines;
    }
}
