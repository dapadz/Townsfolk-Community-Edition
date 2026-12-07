package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.book.BookAccounts.Flow;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.economy.CivicPolicy.Setting;
import com.eli.townsfolk.village.health.Clinic;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Settles completed municipal services. Each receipt goes to the treasury once. Only outside
 * payments can finance bonuses, so a waived charge cannot create money or generate a tip. Site
 * totals are a breakdown of the treasury journal, never a second spendable balance.
 */
public final class MunicipalServices {
    private static final int USES = 0,
            RECEIPTS = 1,
            WAGES = 2,
            BONUSES = 3,
            SUPPLIES = 4,
            COLUMNS = 5;
    private final Village village;
    private final TreeMap<Long, Map<Long, long[]>> history = new TreeMap<>();

    MunicipalServices(Village village) {
        this.village = village;
    }

    private static boolean reported(Building site) {
        return site.type == BuildingType.BATHHOUSE
                || site.type == BuildingType.HOSPITAL
                || site.type == BuildingType.STABLE
                || site.type == BuildingType.TOWN_SQUARE
                || site.type.hasLodging();
    }

    private long[] row(ServerLevel level, Building site) {
        long today = Calendar.day(level);
        history.headMap(today - 6, false).clear();
        history.tailMap(today, false).clear();
        return history.computeIfAbsent(today, key -> new LinkedHashMap<>())
                .computeIfAbsent(site.framePos.asLong(), key -> new long[COLUMNS]);
    }

    void wage(ServerLevel level, UUID worker, int paid) {
        if (paid <= 0) return;
        var assignment = village.farms.get(worker);
        if (assignment == null) return;
        var site = village.buildings.get(assignment.building());
        if (site != null && reported(site)) row(level, site)[WAGES] += paid;
    }

    void supplies(ServerLevel level, BlockPos destination, int paid) {
        var site = village.buildings.get(destination.asLong());
        if (site != null && reported(site)) row(level, site)[SUPPLIES] += paid;
    }

    private @Nullable TownsfolkEntity attendant(Building site, Profession role) {
        for (var worker : village.residents()) {
            if (worker.getProfession() != role
                    || !worker.isAlive()
                    || worker.isSleeping()
                    || worker.isIll()
                    || worker.isJailed()
                    || worker.isUnderArrest()
                    || !site.ownsPointsAt(worker.blockPosition())) continue;
            var assignment = village.farms.get(worker.getUUID());
            if (assignment != null && assignment.building() == site.framePos.asLong())
                return worker;
        }
        return null;
    }

    private void post(
            ServerLevel level,
            @Nullable Building site,
            Flow flow,
            int paid,
            @Nullable TownsfolkEntity worker,
            int bonusBase) {
        village.earn(level, paid, flow);
        int bonus = 0;
        if (worker != null && worker.isAlive() && worker.getVillage() == village) {
            int amount =
                    (int)
                            ((long) Math.min(paid, bonusBase)
                                    * village.economy.policy.get(Setting.BONUS)
                                    / 100);
            if (amount > 0 && worker.getPurse() <= Integer.MAX_VALUE - amount) {
                bonus = village.withdraw(level, amount, Flow.BONUS, false);
                if (bonus > 0) village.payroll.bonus(worker, bonus);
            }
        }
        if (site != null) {
            var entry = row(level, site);
            entry[USES]++;
            entry[RECEIPTS] += paid;
            entry[BONUSES] += bonus;
        }
        VillageSavedData.get(level).setDirty();
    }

    /**
     * Daily passes survive a path reset, a remount and a world reload. Low-income users keep their
     * meal reserve.
     */
    private void dayPass(
            ServerLevel level,
            @Nullable Building site,
            TownsfolkEntity payer,
            Setting tariff,
            Flow flow,
            @Nullable Profession role) {
        var tag = payer.getPersistentData();
        long today = Calendar.day(level);
        String key = "townsfolk_pass_" + tariff.key();
        if (tag.contains(key)
                && tag.getLong(key) >= today
                && tag.hasUUID(key + "_town")
                && village.id.equals(tag.getUUID(key + "_town"))) return;
        tag.putLong(key, today);
        tag.putUUID(key + "_town", village.id);
        int due = village.economy.policy.get(tariff);
        int free = village.economy.tradingCash(payer) - VillageEconomy.FOOD_RESERVE;
        int paid = payer.isChild() || free < due ? 0 : payer.spend(due);
        if (paid > 0 && tariff != Setting.BATH) {
            village.economy.closeWeek(level);
            village.economy.workingExpense(payer, paid);
        }
        var employee = site == null || role == null || paid == 0 ? null : attendant(site, role);
        post(level, site, flow, paid, employee, paid);
    }

    /** Called after the visitor reaches a reserved place in a functioning bathhouse. */
    public void bathe(ServerLevel level, Building site, TownsfolkEntity guest) {
        if (site.type == BuildingType.BATHHOUSE
                && village.buildings.get(site.framePos.asLong()) == site)
            dayPass(level, site, guest, Setting.BATH, Flow.BATH, Profession.BATH_ATTENDANT);
    }

    /** Charge a commercial rider only after the stable's horse starts taking a delivery route. */
    public void ride(ServerLevel level, Building stable, TownsfolkEntity rider) {
        if (stable.type == BuildingType.STABLE && rider.getVillage() == village)
            dayPass(level, stable, rider, Setting.STABLE, Flow.STABLE, Profession.GROOM);
    }

    /** A stall reservation alone, or a seller unable to attend, never triggers a fee. */
    public void stall(ServerLevel level, BlockPos stall, TownsfolkEntity vendor) {
        if (!stall.equals(Market.stallOf(village, vendor))) return;
        var site = village.nearest(BuildingType.TOWN_SQUARE, stall);
        dayPass(level, site, vendor, Setting.STALL, Flow.STALL, null);
    }

    public void care(
            ServerLevel level, Clinic clinic, TownsfolkEntity worker, int paid, int medicine) {
        var site =
                village.buildingsOf(BuildingType.HOSPITAL).stream()
                        .filter(b -> b.clinic == clinic)
                        .findFirst()
                        .orElse(null);
        post(level, site, Flow.CLINIC, paid, worker, Math.max(0, paid - medicine));
    }

    void lodging(ServerLevel level, Building inn, @Nullable TownsfolkEntity keeper, int paid) {
        post(level, inn, Flow.LODGING, paid, keeper, paid);
    }

    void describe(long today, JsonObject out) {
        var sites = new JsonArray();
        for (Building site : village.buildings.values()) {
            if (!reported(site)) continue;
            long id = site.framePos.asLong();
            long[] totals = new long[COLUMNS];
            for (var day : history.subMap(today - 6, true, today, true).values()) {
                var values = day.get(id);
                if (values != null) for (int i = 0; i < COLUMNS; i++) totals[i] += values[i];
            }
            if (site.type.hasLodging()
                    && totals[USES] == 0
                    && site.beds.stream().noneMatch(site.venuePolicy.rooms::municipal)) continue;
            sites.add(
                    Text.row(
                            id,
                            site.customName().isBlank()
                                    ? site.type.displayName
                                    : Text.literal(site.customName()),
                            totals[USES],
                            totals[RECEIPTS],
                            totals[WAGES],
                            totals[BONUSES],
                            totals[SUPPLIES]));
        }
        out.add("municipalSites", sites);
    }

    ListTag save() {
        var list = new ListTag();
        history.forEach(
                (day, sites) ->
                        sites.forEach(
                                (id, values) -> {
                                    var tag = new CompoundTag();
                                    tag.putLong("Day", day);
                                    tag.putLong("Site", id);
                                    tag.putLongArray("Totals", values);
                                    list.add(tag);
                                }));
        return list;
    }

    void load(CompoundTag tag) {
        history.clear();
        for (var entry : tag.getList("Services", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            history.computeIfAbsent(row.getLong("Day"), key -> new LinkedHashMap<>())
                    .put(row.getLong("Site"), Arrays.copyOf(row.getLongArray("Totals"), COLUMNS));
            if (history.size() > 7) history.pollFirstEntry();
        }
    }
}
