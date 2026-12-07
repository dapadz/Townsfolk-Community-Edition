package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.MunicipalSupply;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;

/**
 * Reports use the village calendar, including skipped nights. Keep only the last complete watch.
 */
final class WatchLog {
    private long day = -1;
    private CompoundTag previous = new CompoundTag();
    private final Set<UUID> threats = new HashSet<>();
    private final Set<UUID> injured = new HashSet<>();
    private final Set<UUID> officers = new HashSet<>();
    private int arrests, slain, died, shots, shields;
    private static final String[] FIELDS = {
        "officers", "threats", "slain", "arrests", "injured", "died", "shots", "shields"
    };

    void rollover(ServerLevel level, Village town) {
        long today = Calendar.day(level);
        if (today != day) {
            previous = day >= 0 && today == day + 1 ? counters() : new CompoundTag();
            if (!previous.isEmpty() && (!officers.isEmpty() || !threats.isEmpty() || died > 0)) {
                town.record(today, VillageEvent.Kind.NOTE, summary());
            }
            day = today;
            threats.clear();
            injured.clear();
            officers.clear();
            arrests = slain = died = shots = shields = 0;
            dirty(level);
        }
        if (Math.floorMod(level.getDayTime(), 24000L) >= 12000) {
            for (var f : town.residents()) {
                if (f.getProfession() == Profession.GUARD
                        && !f.isSleeping()
                        && !f.isSworn()
                        && ResidentRoutine.guardOnDuty(f)
                        && officers.add(f.getUUID())) dirty(level);
            }
        }
    }

    private static void dirty(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
    }

    void alarm(ServerLevel level, LivingEntity hostile) {
        if (threats.size() < 512 && threats.add(hostile.getUUID())) dirty(level);
    }

    void hurt(ServerLevel level, TownsfolkEntity officer, boolean wounded, boolean shield) {
        if (shield) shields++;
        if (wounded && injured.add(officer.getUUID()) || shield) dirty(level);
    }

    void defeat(ServerLevel level, LivingEntity enemy) {
        alarm(level, enemy);
        slain++;
        dirty(level);
    }

    void loss(ServerLevel level) {
        died++;
        dirty(level);
    }

    void arrest(ServerLevel level) {
        arrests++;
        dirty(level);
    }

    void shot(ServerLevel level) {
        shots++;
        dirty(level);
    }

    private net.minecraft.network.chat.Component summary() {
        return Text.t(
                "village.defense.bulletin",
                previous.getInt("threats"),
                previous.getInt("slain"),
                previous.getInt("arrests"),
                previous.getInt("died"));
    }

    void news(JsonArray news, long date) {
        if (date == day
                && !previous.isEmpty()
                && (previous.getInt("threats") > 0 || previous.getInt("arrests") > 0))
            news.add(Text.json(summary()));
    }

    void describe(ServerLevel level, Village town, JsonObject out) {
        var record = previous.isEmpty() ? counters() : previous;
        out.addProperty("partial", previous.isEmpty());
        for (String field : FIELDS) out.addProperty(field, record.getInt(field));
        int unarmed = 0, missingArmor = 0, arrows = 0, archers = 0;
        for (var guard : town.residents()) {
            if (guard.getProfession() != Profession.GUARD) continue;
            if (!MunicipalSupply.weapon(guard.getMainHandItem())) unarmed++;
            if (guard.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) missingArmor++;
            if (guard.getMainHandItem().is(Items.BOW)
                    || guard.getMainHandItem().is(Items.CROSSBOW)) {
                archers++;
                arrows += WorkSupplies.count(guard.inventory, MunicipalSupply.AMMO);
            }
        }
        out.addProperty("unarmed", unarmed);
        out.addProperty("missingArmor", missingArmor);
        out.addProperty("lowAmmo", arrows < 8 * archers);
        var forecast = town.economy.forecast(level);
        if (forecast.observedDays() > 0) out.addProperty("runway", forecast.runwayDays());
        out.addProperty("spendable", town.economy.discretionaryCash(level));
    }

    private CompoundTag counters() {
        var tag = new CompoundTag();
        tag.putInt("officers", officers.size());
        tag.putInt("threats", threats.size());
        tag.putInt("slain", slain);
        tag.putInt("arrests", arrests);
        tag.putInt("injured", injured.size());
        tag.putInt("died", died);
        tag.putInt("shots", shots);
        tag.putInt("shields", shields);
        return tag;
    }

    private static ListTag pack(Set<UUID> ids) {
        var rows = new ListTag();
        for (var id : ids) rows.add(net.minecraft.nbt.NbtUtils.createUUID(id));
        return rows;
    }

    private static void unpack(Set<UUID> ids, ListTag rows) {
        ids.clear();
        for (var row : rows)
            if (((net.minecraft.nbt.IntArrayTag) row).size() == 4)
                ids.add(net.minecraft.nbt.NbtUtils.loadUUID(row));
    }

    CompoundTag save() {
        var tag = counters();
        tag.putLong("Day", day);
        tag.put("Previous", previous.copy());
        tag.put("Targets", pack(threats));
        tag.put("Wounded", pack(injured));
        tag.put("Duty", pack(officers));
        return tag;
    }

    void load(CompoundTag tag) {
        day = tag.contains("Day") ? tag.getLong("Day") : -1;
        previous = tag.getCompound("Previous").copy();
        arrests = tag.getInt("arrests");
        slain = tag.getInt("slain");
        shots = tag.getInt("shots");
        died = tag.getInt("died");
        shields = tag.getInt("shields");
        unpack(threats, tag.getList("Targets", Tag.TAG_INT_ARRAY));
        unpack(injured, tag.getList("Wounded", Tag.TAG_INT_ARRAY));
        unpack(officers, tag.getList("Duty", Tag.TAG_INT_ARRAY));
    }
}
