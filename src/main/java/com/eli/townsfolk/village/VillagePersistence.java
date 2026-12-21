package com.eli.townsfolk.village;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.mission.Mission;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Map.Entry;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

/** Encodes village NBT and restores legacy saves in dependency order. */
final class VillagePersistence {
    private VillagePersistence() {}

    static CompoundTag save(Village village, VillageTreasury vault) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("VillageSchema", 3);
        saveServices(village, tag);
        saveAssignments(village, tag);
        saveSettings(village, tag);
        vault.saveBalance(tag);
        saveBuildings(village, tag);
        saveCommunity(village, tag);
        saveWorld(village, tag);
        saveClaims(village, tag);
        return tag;
    }

    /** Resolve buildings and residents before restoring services that reference them. */
    static void load(Village village, VillageTreasury vault, CompoundTag tag) {
        loadSettings(village, tag);
        vault.loadBalance(tag);
        loadBuildings(village, tag);
        loadCommunity(village, tag);
        loadWorld(village, tag);
        loadClaims(village, tag);
        loadAssignments(village, tag);
        migrateNames(village, tag);
        loadServices(village, tag);
    }

    private static void saveServices(Village village, CompoundTag tag) {
        tag.put("Territory", village.territory.save());
        tag.put("Farms", village.farms.save());
        tag.put("MissedShifts", village.shifts.save());
        tag.put("Hiring", village.hiring.save());
        tag.put("Families", village.families.save());
        tag.put("Meetings", village.meetings.save());
        tag.put("RoomLeases", village.rentals.save());
        tag.put("Genealogy", village.historyFamily.save());
        tag.put("Payroll", village.payroll.save());
        tag.put("Pensions", village.pensions.save());
        tag.put("SickCover", village.sickLeave.save());
        tag.put("Economy", village.economy.save());
        tag.put("Couriers", village.deliveries.save());
        tag.put("Justice", village.justice.save());
        tag.put("Watch", village.watch.save());
        tag.put("CityDefense", village.defense.save());
        tag.put("Banquets", village.celebrations.save());
        ListTag residents = new ListTag();
        village.roster.values().forEach(r -> residents.add(r.save()));
        tag.put("Residents", residents);
        ListTag loans = new ListTag();
        village.resourceLoans.values().forEach(loan -> loans.add(loan.save()));
        tag.put("ResourceLoans", loans);
        tag.put("BankAccounts", village.bankAccounts.save());
    }

    private static void loadServices(Village village, CompoundTag tag) {
        village.farms.load(tag.getList("Farms", Tag.TAG_COMPOUND));
        village.shifts.load(tag.getList("MissedShifts", Tag.TAG_COMPOUND));
        village.hiring.load(tag.getCompound("Hiring"));
        village.families.load(tag.getCompound("Families"));
        village.meetings.load(tag.getCompound("Meetings"));
        village.rentals.load(tag.getList("RoomLeases", Tag.TAG_COMPOUND));
        village.historyFamily.load(tag.getCompound("Genealogy"));
        village.payroll.load(tag.getList("Payroll", Tag.TAG_COMPOUND));
        village.pensions.load(tag.getList("Pensions", Tag.TAG_COMPOUND));
        village.sickLeave.load(tag.getList("SickCover", Tag.TAG_COMPOUND));
        village.economy.load(tag.getCompound("Economy"));
        village.deliveries.load(tag.getCompound("Couriers"));
        village.justice.load(tag.getCompound("Justice"));
        village.watch.load(tag.getCompound("Watch"));
        village.defense.load(tag.getCompound("CityDefense"));
        village.celebrations.load(tag.getList("Banquets", Tag.TAG_COMPOUND));
        if (tag.contains("Residents")) village.families.clearMissingEngagements();
        if (tag.contains("Territory"))
            village.territory.load(tag.getList("Territory", Tag.TAG_COMPOUND));
        else village.territory.rebuild(village.buildings.values());
    }

    private static void saveAssignments(Village village, CompoundTag tag) {
        ListTag beds = new ListTag();
        village.medicalBeds.forEach(
                (pos, patient) -> {
                    CompoundTag bed = new CompoundTag();
                    bed.putLong("Bed", pos.asLong());
                    bed.putUUID("Patient", patient);
                    beds.add(bed);
                });
        tag.put("MedicalBeds", beds);
        ListTag bookings = new ListTag();
        village.guestBeds.forEach(
                (pos, guest) -> {
                    CompoundTag booking = new CompoundTag();
                    booking.putLong("Bed", pos.asLong());
                    booking.putUUID("Guest", guest);
                    booking.putLong("Until", village.guestBedUntil.getOrDefault(pos, 0L));
                    bookings.add(booking);
                });
        tag.put("GuestBeds", bookings);
        ListTag cells = new ListTag();
        village.cellOwners.forEach(
                (pos, prisoner) -> {
                    CompoundTag cell = new CompoundTag();
                    cell.putLong("Bed", pos.asLong());
                    cell.putUUID("Prisoner", prisoner);
                    cells.add(cell);
                });
        tag.put("CellOwners", cells);
        ListTag shops = new ListTag();
        village.shopOwners.forEach(
                (frame, owner) -> {
                    CompoundTag shop = new CompoundTag();
                    shop.putLong("Frame", frame.asLong());
                    shop.putUUID("Owner", owner);
                    shops.add(shop);
                });
        tag.put("ShopOwners", shops);
    }

    private static void loadAssignments(Village village, CompoundTag tag) {
        for (Tag rawEntry : tag.getList("CellOwners", Tag.TAG_COMPOUND)) {
            CompoundTag cell = (CompoundTag) rawEntry;
            if (cell.hasUUID("Prisoner"))
                village.cellOwners.put(BlockPos.of(cell.getLong("Bed")), cell.getUUID("Prisoner"));
        }
        for (Tag rawEntry : tag.getList("ShopOwners", Tag.TAG_COMPOUND)) {
            CompoundTag shop = (CompoundTag) rawEntry;
            if (shop.hasUUID("Owner"))
                village.shopOwners.put(BlockPos.of(shop.getLong("Frame")), shop.getUUID("Owner"));
        }
        for (Tag rawEntry :
                tag.getInt("VillageSchema") >= 3
                        ? tag.getList("MedicalBeds", Tag.TAG_COMPOUND)
                        : new ListTag()) {
            CompoundTag bed = (CompoundTag) rawEntry;
            if (bed.hasUUID("Patient"))
                village.medicalBeds.put(BlockPos.of(bed.getLong("Bed")), bed.getUUID("Patient"));
        }
        for (Tag rawEntry : tag.getList("GuestBeds", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) rawEntry;
            if (!entry.hasUUID("Guest")) continue;
            BlockPos bed = BlockPos.of(entry.getLong("Bed"));
            village.guestBeds.put(bed, entry.getUUID("Guest"));
            village.guestBedUntil.put(bed, entry.getLong("Until"));
        }
        village.bankAccounts.load(tag.getCompound("BankAccounts"));
        for (Tag rawEntry : tag.getList("ResourceLoans", Tag.TAG_COMPOUND)) {
            ResourceLoan loan = ResourceLoan.load((CompoundTag) rawEntry);
            if (loan != null) village.resourceLoans.put(loan.borrower, loan);
        }
        for (Tag raw : tag.getList("Residents", Tag.TAG_COMPOUND)) {
            CompoundTag residentTag = (CompoundTag) raw;
            if (residentTag.hasUUID("id")) {
                ResidentRecord resident = ResidentRecord.load(residentTag);
                village.roster.put(resident.id, resident);
            }
        }
    }

    private static void saveSettings(Village village, CompoundTag tag) {
        tag.putUUID("id", village.id);
        tag.putString("name", village.name);
        tag.put("hall", NbtUtils.writeBlockPos(village.townHallFrame));
        tag.putLong("founded", village.founded);
        tag.putLong("lastScan", village.lastScan);
        tag.putLong("lastVisitor", village.lastVisitor);
        tag.putLong("lastCaravanDay", village.lastCaravanDay);
        tag.putLong("lastMerchant", village.lastMerchant);
        tag.putLong("lastBirth", village.lastBirth);
        tag.putInt("emeralds", village.emeraldsEarned);
        tag.putBoolean("officials", village.officialsSpawned);
        tag.putInt("tax", village.taxRate);
        tag.putInt("coffers", village.coffers);
        tag.putInt("exportLevel", village.exportLevel);
        tag.putLong("lastExportDay", village.lastExportDay);
        tag.putInt("workStart", village.workStart);
        tag.putInt("workEnd", village.workEnd);
        tag.putBoolean("discoverByEmblems", village.discoverByEmblems);
        tag.putLongArray(
                "RemovedZones", village.removedZones.stream().mapToLong(Long::longValue).toArray());
        CompoundTag hours = new CompoundTag();
        village.agendaHours.forEach(
                (slot, window) -> hours.putIntArray(slot.key(), window.bounds()));
        tag.put("AgendaHours", hours);
        tag.putLong("lastTaxDay", village.lastTaxDay);
        tag.putInt("treasury", village.treasury);
    }

    private static void loadSettings(Village village, CompoundTag tag) {
        village.founded = tag.getLong("founded");
        village.lastScan = tag.getLong("lastScan");
        village.lastVisitor = tag.getLong("lastVisitor");
        village.lastCaravanDay =
                tag.contains("lastCaravanDay") ? tag.getLong("lastCaravanDay") : -1L;
        village.lastMerchant = tag.getLong("lastMerchant");
        village.lastBirth = tag.getLong("lastBirth");
        village.emeraldsEarned = tag.getInt("emeralds");
        village.officialsSpawned = tag.getBoolean("officials");
        if (tag.contains("tax")) {
            village.taxRate = tag.getInt("tax");
        }

        if (tag.contains("coffers")) {
            village.coffers = tag.getInt("coffers");
        }

        if (tag.contains("exportLevel")) {
            village.exportLevel = tag.getInt("exportLevel");
        }

        village.lastExportDay = tag.contains("lastExportDay") ? tag.getLong("lastExportDay") : -1L;
        if (tag.contains("workStart")) {
            village.workStart = tag.getInt("workStart");
        }

        if (tag.contains("workEnd")) {
            village.workEnd = tag.getInt("workEnd");
        }
        if (tag.contains("discoverByEmblems")) {
            village.discoverByEmblems = tag.getBoolean("discoverByEmblems");
        }
        for (long removed : tag.getLongArray("RemovedZones")) village.removedZones.add(removed);
        for (VillageAgenda.Slot slot : VillageAgenda.Slot.values()) {
            int[] time = tag.getCompound("AgendaHours").getIntArray(slot.key());
            if (time.length != 2) continue;
            var window = new VillageAgenda.Window(time[0], time[1]);
            if (window.valid()) village.agendaHours.put(slot, window);
        }

        village.lastTaxDay = tag.contains("lastTaxDay") ? tag.getLong("lastTaxDay") : -1L;
        village.treasury = tag.getInt("treasury");
    }

    private static void saveBuildings(Village village, CompoundTag tag) {
        ListTag buildings = new ListTag();

        for (Building building : village.buildings.values()) {
            buildings.add(building.save());
        }

        tag.put("buildings", buildings);
        ListTag beds = new ListTag();

        for (Entry<Long, UUID> entry : village.bedOwners.entrySet()) {
            CompoundTag bed = new CompoundTag();
            bed.putLong("bed", entry.getKey());
            bed.putUUID("owner", entry.getValue());
            Long home = village.savedHome(entry.getKey());
            if (home != null) {
                bed.putLong("home", home);
                if (village.fixedHomes.contains(entry.getValue()))
                    bed.putBoolean("ManualHome", true);
            }
            beds.add(bed);
        }

        tag.put("beds", beds);
    }

    private static void loadBuildings(Village village, CompoundTag tag) {
        ListTag buildings = tag.getList("buildings", Tag.TAG_COMPOUND);

        for (int index = 0; index < buildings.size(); index++) {
            Building building = Building.load(buildings.getCompound(index));
            if (building != null) {
                village.buildings.put(building.framePos.asLong(), building);
            }
        }
        BuildingZones.refreshOwnership(village);

        ListTag beds = tag.getList("beds", Tag.TAG_COMPOUND);

        for (int index = 0; index < beds.size(); index++) {
            CompoundTag compound = beds.getCompound(index);
            if (compound.hasUUID("owner")) {
                long bed = compound.getLong("bed");
                village.bedOwners.put(bed, compound.getUUID("owner"));
                if (compound.contains("home", Tag.TAG_LONG)) {
                    village.restoreHome(bed, compound.getLong("home"));
                    if (compound.getBoolean("ManualHome"))
                        village.fixedHomes.add(compound.getUUID("owner"));
                }
            }
        }
    }

    private static void saveCommunity(Village village, CompoundTag tag) {
        ListTag history = new ListTag();

        for (VillageEvent event : village.history) {
            history.add(event.save());
        }

        tag.put("history", history);
        tag.putInt("tithesToday", village.tithesToday);
        tag.putInt("stipendToday", village.stipendToday);
        tag.putLong("lastSocialDay", village.lastSocialDay);
        tag.putLong("lastFestivalDay", village.lastFestivalDay);
        ListTag missions = new ListTag();

        for (Mission mission : village.missions) {
            missions.add(mission.save());
        }

        tag.put("missions", missions);
        tag.putLong("lastMissionDay", village.lastMissionDay);
        tag.putLong("weddingDay", village.weddingDay);
        if (village.weddingGroom != null) {
            tag.putUUID("weddingGroom", village.weddingGroom);
        }

        if (village.weddingBride != null) {
            tag.putUUID("weddingBride", village.weddingBride);
        }

        tag.putString("weddingGroomName", village.weddingGroomName);
        tag.putString("weddingBrideName", village.weddingBrideName);
        tag.putBoolean("weddingHeld", village.weddingHeld);
        tag.putLong("funeralDay", village.funeralDay);
        tag.put("Parish", village.parish.save());
        Text.save(tag, "funeralFor", village.funeralFor);
        ListTag mourners = new ListTag();

        for (UUID id : village.funeralMourners) {
            mourners.add(NbtUtils.createUUID(id));
        }

        tag.put("funeralMourners", mourners);
        tag.putLong("lastAgendaDay", village.lastAgendaDay);
    }

    private static void loadCommunity(Village village, CompoundTag tag) {
        ListTag history = tag.getList("history", Tag.TAG_COMPOUND);

        for (int index = 0; index < history.size(); index++) {
            village.history.add(VillageEvent.load(history.getCompound(index)));
        }

        village.tithesToday = tag.getInt("tithesToday");
        village.stipendToday = tag.getInt("stipendToday");
        village.lastSocialDay = tag.contains("lastSocialDay") ? tag.getLong("lastSocialDay") : -1L;
        village.lastFestivalDay =
                tag.contains("lastFestivalDay") ? tag.getLong("lastFestivalDay") : -1L;

        for (Tag element : tag.getList("missions", Tag.TAG_COMPOUND)) {
            village.missions.add(Mission.load((CompoundTag) element));
        }

        village.lastMissionDay =
                tag.contains("lastMissionDay") ? tag.getLong("lastMissionDay") : -1L;
        village.weddingDay = tag.contains("weddingDay") ? tag.getLong("weddingDay") : -1L;
        village.weddingGroom = tag.hasUUID("weddingGroom") ? tag.getUUID("weddingGroom") : null;
        village.weddingBride = tag.hasUUID("weddingBride") ? tag.getUUID("weddingBride") : null;
        village.weddingGroomName = tag.getString("weddingGroomName");
        village.weddingBrideName = tag.getString("weddingBrideName");
        village.weddingHeld = tag.getBoolean("weddingHeld");
        village.funeralDay = tag.contains("funeralDay") ? tag.getLong("funeralDay") : -1L;
        village.parish.load(tag.getCompound("Parish"));
        village.funeralFor = Text.load(tag, "funeralFor");

        for (Tag element2 : tag.getList("funeralMourners", Tag.TAG_INT_ARRAY)) {
            village.funeralMourners.add(NbtUtils.loadUUID(element2));
        }

        village.lastAgendaDay = tag.contains("lastAgendaDay") ? tag.getLong("lastAgendaDay") : -1L;
    }

    private static void saveWorld(Village village, CompoundTag tag) {
        ListTag decor = new ListTag();

        for (int index = 0; index < village.decorPos.size(); index++) {
            CompoundTag decorEntry = new CompoundTag();
            decorEntry.putLong("p", village.decorPos.get(index));
            decorEntry.putString("b", village.decorBlock.get(index));
            decor.add(decorEntry);
        }

        tag.putBoolean("eventBlocks", true);
        tag.put("decor", decor);
        tag.putLong("decorDay", village.decorDay);
        tag.putLongArray("heldPoi", village.heldPoi.stream().mapToLong(Long::longValue).toArray());
        tag.putLong("lastRaidDay", village.lastRaidDay);
        tag.putLong("raidRollDay", village.raidRollDay);
        tag.putLong("stallDay", village.stallDay);
        tag.putInt("watchedRaid", village.watchedRaid);
        ListTag journeys = new ListTag();
        journeys.addAll(village.expeditions);
        tag.put("expeditions", journeys);
        tag.putLongArray(
                "protectedTrees",
                village.protectedTrees.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray(
                "unfinishedFells",
                village.unfinishedFells.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray(
                "builtLogs", village.builtLogs.stream().mapToLong(Long::longValue).toArray());
        tag.putLong("cakePos", village.cakePos);
        tag.putLong("cakeDay", village.cakeDay);
        tag.putInt("notoriety", village.notoriety);
        tag.putLongArray("stalls", village.stalls.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray(
                "raisedStalls", village.raisedStalls.stream().mapToLong(Long::longValue).toArray());
        tag.put("seenDay", saveDays(village.seenDay));
        tag.putLong("marketDay", village.marketDay);
        tag.putLongArray(
                "washingLines", village.washingLines.stream().mapToLong(Long::longValue).toArray());
        tag.putLongArray("posters", village.posters.stream().mapToLong(Long::longValue).toArray());
        tag.putLong("posterDay", village.posterDay);
        tag.putLong("decorSweepDay", village.decorSweepDay);
        tag.putLong("crierDay", village.crierDay);
    }

    private static void loadWorld(Village village, CompoundTag tag) {
        // Legacy saves used permanent counters and ordinary banners. Their coordinates
        // cannot establish ownership, especially if a player has replaced the block.
        if (tag.getBoolean("eventBlocks")) {
            for (Tag rawEntry : tag.getList("decor", Tag.TAG_COMPOUND)) {
                CompoundTag entry = (CompoundTag) rawEntry;
                village.decorPos.add(entry.getLong("p"));
                village.decorBlock.add(entry.getString("b"));
            }
            if (tag.contains("decorDay")) village.decorDay = tag.getLong("decorDay");
            if (tag.contains("marketDay")) village.marketDay = tag.getLong("marketDay");
            for (long pos : tag.getLongArray("stalls")) village.stalls.add(pos);
            for (long pos : tag.getLongArray("raisedStalls")) village.raisedStalls.add(pos);
        }

        for (long poi : tag.getLongArray("heldPoi")) {
            village.heldPoi.add(poi);
        }

        village.raidRollDay = tag.contains("raidRollDay") ? tag.getLong("raidRollDay") : -1L;
        village.lastRaidDay = tag.contains("lastRaidDay") ? tag.getLong("lastRaidDay") : -1000L;
        village.stallDay = tag.contains("stallDay") ? tag.getLong("stallDay") : -1L;
        village.watchedRaid = tag.contains("watchedRaid") ? tag.getInt("watchedRaid") : -1;

        for (Tag journey : tag.getList("expeditions", Tag.TAG_COMPOUND)) {
            village.expeditions.add((CompoundTag) journey);
        }

        for (long tree : tag.getLongArray("protectedTrees")) {
            village.protectedTrees.add(tree);
        }

        for (long fell : tag.getLongArray("unfinishedFells")) {
            village.unfinishedFells.add(fell);
        }

        for (long log : tag.getLongArray("builtLogs")) {
            village.builtLogs.add(log);
        }

        village.cakePos = tag.contains("cakePos") ? tag.getLong("cakePos") : Long.MIN_VALUE;
        village.cakeDay = tag.contains("cakeDay") ? tag.getLong("cakeDay") : -1L;
        village.notoriety = tag.getInt("notoriety");

        loadDays(tag.getList("seenDay", Tag.TAG_COMPOUND), village.seenDay);
        for (long line : tag.getLongArray("washingLines")) {
            village.washingLines.add(line);
        }

        for (long poster : tag.getLongArray("posters")) {
            village.posters.add(poster);
        }

        village.posterDay = tag.contains("posterDay") ? tag.getLong("posterDay") : -1L;
        village.decorSweepDay = tag.contains("decorSweepDay") ? tag.getLong("decorSweepDay") : -1L;
        village.crierDay = tag.contains("crierDay") ? tag.getLong("crierDay") : -1L;
    }

    private static void saveClaims(Village village, CompoundTag tag) {
        ListTag shafts = new ListTag();

        for (Entry<Long, LinkedHashSet<Long>> entry : village.shaftDug.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                CompoundTag shaft = new CompoundTag();
                shaft.putLong("k", entry.getKey());
                shaft.putLongArray(
                        "d", entry.getValue().stream().mapToLong(Long::longValue).toArray());
                shafts.add(shaft);
            }
        }

        tag.put("shaftDug", shafts);
        if (village.owner != null) {
            tag.putUUID("owner", village.owner);
            tag.putString("ownerName", village.ownerName);
        }

        tag.putInt("charterEra", village.charterEra);
        tag.put("retinue", saveDays(village.retinue));
    }

    private static void loadClaims(Village village, CompoundTag tag) {
        for (Tag element5 : tag.getList("shaftDug", Tag.TAG_COMPOUND)) {
            CompoundTag shaft = (CompoundTag) element5;
            var dug = new LinkedHashSet<Long>();

            for (long block : shaft.getLongArray("d")) {
                dug.add(block);
            }

            if (!dug.isEmpty()) {
                village.shaftDug.put(shaft.getLong("k"), dug);
            }
        }

        if (tag.hasUUID("owner")) {
            village.owner = tag.getUUID("owner");
            village.ownerName = tag.getString("ownerName");
        }

        if (tag.contains("charterEra")) {
            village.charterEra = tag.getInt("charterEra");
        }

        loadDays(tag.getList("retinue", Tag.TAG_COMPOUND), village.retinue);
    }

    private static void migrateNames(Village village, CompoundTag tag) {
        if (!tag.contains("VillageSchema")) {
            village.weddingGroomName =
                    com.eli.townsfolk.entity.RussianNames.migrateFull(
                            village.weddingGroomName, false);
            village.weddingBrideName =
                    com.eli.townsfolk.entity.RussianNames.migrateFull(
                            village.weddingBrideName, true);
            for (CompoundTag journey : village.expeditions) {
                CompoundTag entity = journey.getCompound("entity");
                if (!entity.getBoolean("ManualName"))
                    journey.putString(
                            "name",
                            com.eli.townsfolk.entity.RussianNames.migrateFull(
                                    journey.getString("name"), entity.getBoolean("Female")));
            }
        }
    }

    private static ListTag saveDays(Map<UUID, Long> days) {
        ListTag rows = new ListTag();
        for (var entry : days.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("id", entry.getKey());
            row.putLong("d", entry.getValue());
            rows.add(row);
        }
        return rows;
    }

    private static void loadDays(ListTag rows, Map<UUID, Long> days) {
        for (Tag entry : rows) {
            CompoundTag row = (CompoundTag) entry;
            if (row.hasUUID("id")) days.put(row.getUUID("id"), row.getLong("d"));
        }
    }
}
