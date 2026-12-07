package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Economy;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;

/** Whole emeralds in the church's actual chests, including donations made by players. */
public final class ChurchFunds {
    private static final int ALMS = 3;

    private ChurchFunds() {}

    public static int balance(ServerLevel level, Building church) {
        if (church == null || church.type != BuildingType.CHURCH) return 0;
        return Village.containersAt(level, church.containers).stream()
                .mapToInt(box -> box.countItem(Items.EMERALD))
                .sum();
    }

    static int withdraw(ServerLevel level, Village village, Building church, int amount) {
        if (amount <= 0
                || church == null
                || church.type != BuildingType.CHURCH
                || village.buildings.get(church.framePos.asLong()) != church) return 0;
        int taken = 0;
        for (var box : Village.containersAt(level, church.containers)) {
            for (int i = 0; i < box.getContainerSize() && taken < amount; i++) {
                if (!box.getItem(i).is(Items.EMERALD)) continue;
                taken += box.removeItem(i, amount - taken).getCount();
                box.setChanged();
            }
            if (taken == amount) break;
        }
        if (taken > 0) {
            village.parish.meals.withdrawn(level, church, taken);
            village.contentsChanged();
            VillageSavedData.get(level).setDirty();
        }
        return taken;
    }

    public static int giveAlms(TownsfolkEntity priest, Building church, TownsfolkEntity recipient) {
        Village village = priest.getVillage();
        if (village == null
                || priest.getProfession() != Profession.PRIEST
                || recipient == priest
                || recipient.getVillage() != village
                || !recipient.isAlive()
                || !recipient.needsAlms()
                || recipient.isJailed()
                || recipient.isSleeping()
                || priest.distanceToSqr(recipient) > 25) return 0;
        int paid = withdraw((ServerLevel) priest.level(), village, church, ALMS) * 100;
        if (paid > 0) recipient.receiveAlms(paid);
        return paid;
    }

    /** Paid to an inn only after a reachable room is secured. A half-emerald remainder is alms. */
    public static boolean shelter(
            ServerLevel level,
            Village village,
            TownsfolkEntity payer,
            int shortfall,
            boolean commit) {
        long today = Calendar.day(level);
        String key = "townsfolk:last_room_aid";
        if (shortfall <= 0
                || shortfall > ALMS * 100
                || payer.isChild()
                || !payer.isAlive()
                || payer.getVillage() != village
                || payer.receivedAlmsToday()
                || payer.isJailed()
                || payer.getPersistentData().contains(key)
                        && today - payer.getPersistentData().getLong(key) < Calendar.WEEK)
            return false;
        int emeralds = (shortfall + 99) / 100;
        for (Building church : village.buildingsOf(BuildingType.CHURCH)) {
            if (!BuildingScanner.contentsLoaded(level, church) || balance(level, church) < emeralds)
                continue;
            if (!commit) return true;
            int amount = withdraw(level, village, church, emeralds);
            if (amount < emeralds) {
                if (amount > 0) payer.receiveAlms(amount * 100);
                return false;
            }
            payer.receiveAlms(amount * 100 - shortfall);
            payer.getPersistentData().putLong(key, today);
            village.record(
                    today,
                    VillageEvent.Kind.NOTE,
                    com.eli.townsfolk.text.Text.t(
                            "village.lodging.sponsored",
                            payer.getFullName(),
                            Economy.format(shortfall)));
            return true;
        }
        return false;
    }

    public static void takeStipend(TownsfolkEntity priest, Building church) {
        Village village = priest.getVillage();
        if (village == null
                || priest.getProfession() != Profession.PRIEST
                || priest.getPurse() >= 400) return;
        ServerLevel level = (ServerLevel) priest.level();
        int excess = balance(level, church) - ALMS;
        if (excess <= 0 || village.residents().stream().anyMatch(f -> f != priest && f.needsAlms()))
            return;
        int share =
                (400 - priest.getPurse())
                        / 100
                        / Math.max(1, village.countProfession(Profession.PRIEST));
        int taken = withdraw(level, village, church, Math.min(excess, share));
        if (taken > 0) {
            priest.earn(taken * 100);
            village.stipendToday += taken;
        }
    }
}
