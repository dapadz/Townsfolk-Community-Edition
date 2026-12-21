package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.hospitality.RentalLedger;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Stable inclinations need no random rolls per tick. Favourite dishes and venues are learned from
 * real visits.
 */
public final class ResidentHabits {
    private static final String MEAL = "townsfolk:usual_meal", MEAL_DAY = "townsfolk:meal_day";
    private static final String VENUE = "townsfolk:usual_venue", VENUE_DAY = "townsfolk:venue_day";

    private ResidentHabits() {}

    private static int trait(TownsfolkEntity f, int seed) {
        long a =
                f.getUUID().getLeastSignificantBits()
                        ^ Long.rotateLeft(f.getUUID().getMostSignificantBits(), seed);
        return Math.floorMod(Long.hashCode(Long.rotateLeft(a, seed) ^ a * (seed + 17L)), 81) + 10;
    }

    public static int devotion(TownsfolkEntity f) {
        if (f.getProfession() == Profession.PRIEST) return 100;
        return f.getPersonality() == Personality.DEVOUT ? 85 + trait(f, 9) / 6 : trait(f, 9);
    }

    public static int sociability(TownsfolkEntity f) {
        return Math.clamp(trait(f, 17) + Math.round(f.getPersonality().sociability * 100), 0, 100);
    }

    public static int diligence(TownsfolkEntity f) {
        return Math.clamp(
                trait(f, 3) + Math.round((f.getPersonality().workSpeed - 1) * 180), 0, 100);
    }

    public static int thrift(TownsfolkEntity f) {
        return Math.clamp(
                trait(f, 7)
                        + (f.getPersonality() == Personality.THRIFTY
                                ? 45
                                : f.getPersonality() == Personality.GENEROUS ? -30 : 0),
                0,
                100);
    }

    public static int travel(TownsfolkEntity f) {
        return Math.min(100, trait(f, 21) + (f.getPersonality() == Personality.CURIOUS ? 25 : 0));
    }

    public static int lead(TownsfolkEntity f, Building site) {
        var from = f.getHomeBed();
        if (from == null && f.getVillage() != null) from = f.getVillage().rentals.bed(f.getUUID());
        int travel = from == null ? 0 : (int) (Math.sqrt(site.doorPos.distSqr(from)) * 6);
        return Math.clamp(80 + diligence(f) * 3 + travel, 100, 800);
    }

    public static int evening(TownsfolkEntity f, int closing) {
        int latest = Math.clamp(closing, Schedule.SLEEP_START, 16000);
        int minutes = Math.clamp((trait(f, 31) + sociability(f) - 60) / 15, 0, 6);
        return Math.min(latest, Schedule.SLEEP_START + minutes * 500);
    }

    public static void ate(TownsfolkEntity f, ItemStack food) {
        if (food.isEmpty() || !f.getProfession().isResidentRole()) return;
        var tag = f.getPersistentData();
        long today = Calendar.day(f.level());
        String id = BuiltInRegistries.ITEM.getKey(food.getItem()).toString();
        if (tag.getString(MEAL).equals(id)) {
            if (tag.getLong(MEAL_DAY) != today) f.addHappiness(2);
        } else if (tag.contains(MEAL) && today - tag.getLong(MEAL_DAY) < 5) return;
        tag.putString(MEAL, id);
        tag.putLong(MEAL_DAY, today);
    }

    public static boolean favourite(TownsfolkEntity f, ItemStack food) {
        return !food.isEmpty()
                && f.getPersistentData()
                        .getString(MEAL)
                        .equals(BuiltInRegistries.ITEM.getKey(food.getItem()).toString());
    }

    public static void visited(TownsfolkEntity f, Building site) {
        if (!f.getProfession().isResidentRole() || !site.type.isVenue()) return;
        var data = f.getPersistentData();
        long day = Calendar.day(f.level());
        if (usual(f) != null && !regular(f, site) && day - data.getLong(VENUE_DAY) < 4) return;
        data.putLong(VENUE, site.framePos.asLong());
        data.putLong(VENUE_DAY, day);
    }

    public static boolean regular(TownsfolkEntity f, Building site) {
        return f.getPersistentData().contains(VENUE)
                && f.getPersistentData().getLong(VENUE) == site.framePos.asLong();
    }

    private static @Nullable Building usual(TownsfolkEntity f) {
        var town = f.getVillage();
        return town == null || !f.getPersistentData().contains(VENUE)
                ? null
                : town.buildings.get(f.getPersistentData().getLong(VENUE));
    }

    public static void describe(TownsfolkEntity f, JsonObject out) {
        var lines = new JsonArray();
        if (f.getProfession() == Profession.PENSIONER && f.getVillage() != null) {
            var old = f.getVillage().pensions.formerTrade(f.getUUID());
            if (old.assignable) {
                out.add("formerTrade", Text.json(old.displayName(f.isFemale())));
                lines.add(Text.json(Text.t("village.leave.former", old.displayName(f.isFemale()))));
            }
        }
        if (f.getVillage() != null && f.getVillage().sickLeave.isCover(f.getUUID()))
            lines.add(Text.json(Text.t("village.leave.cover")));
        if (f.getProfession() != Profession.GUARD)
            lines.add(
                    Text.json(
                            Text.t(
                                    "village.lodging.bedtime",
                                    VillageAgenda.time(
                                            ResidentRoutine.bedtime(f, f.getVillage())))));
        lines.add(
                Text.json(
                        Text.t("village.lodging.traits", sociability(f), diligence(f), thrift(f))));
        lines.add(Text.json(Text.t("village.lodging.belief", devotion(f), travel(f))));
        var id = ResourceLocation.tryParse(f.getPersistentData().getString(MEAL));
        if (id != null)
            BuiltInRegistries.ITEM
                    .getOptional(id)
                    .ifPresent(
                            item ->
                                    lines.add(
                                            Text.json(
                                                    Text.t(
                                                            "village.lodging.dish",
                                                            new ItemStack(item).getHoverName()))));
        Building place =
                f.getVillage() == null || f.getFavouritePlace() == null
                        ? null
                        : f.getVillage().buildings.get(f.getFavouritePlace().asLong());
        if (place != null)
            lines.add(Text.json(Text.t("village.lodging.place", RentalLedger.name(place))));
        Building venue = usual(f);
        if (venue != null && venue != place)
            lines.add(Text.json(Text.t("village.lodging.usual", RentalLedger.name(venue))));
        out.add("habits", lines);
    }
}
