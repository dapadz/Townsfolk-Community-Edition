package com.eli.townsfolk.village.economy;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingZones;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class ResidentLifeTest {
    private static ResidentRecord join(Village town, int number, Profession role) {
        ResidentRecord record = new ResidentRecord();
        record.id = new UUID(0, number);
        record.profession = role.key();
        record.position = BlockPos.ZERO;
        record.status = "";
        record.name = "Resident " + number;
        town.roster.put(record.id, record);
        return record;
    }

    @Test
    void emptySurveyCannotGroupOrDisplaceExistingFlats() {
        var flat = List.of(new BoundingBox(4, 64, 5, 8, 66, 8));
        assertFalse(BuildingZones.strictlyInside(flat, List.of()));
        assertFalse(BuildingZones.strictlyInside(List.of(), flat));
        assertFalse(BuildingZones.strictlyInside(flat, flat));
        assertTrue(
                BuildingZones.strictlyInside(flat, List.of(new BoundingBox(2, 63, 2, 9, 73, 11))));
    }

    @Test
    void firstDayOfTheCalendarIsNotTheBeginningOfLife() {
        var town = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
        var resident = join(town, 1, Profession.FARMER);
        resident.birthDay = -158;
        assertEquals(-158, ResidentRecord.load(resident.save()).birthDay);
        resident.birthDay = -1;
        var tag = resident.save();
        assertEquals(-1, ResidentRecord.load(tag).birthDay);
        tag.remove("birthKnown");
        assertEquals(TownsfolkEntity.UNKNOWN_BIRTH, ResidentRecord.load(tag).birthDay);
        tag.putLong("birthDay", -174);
        assertEquals(-174, ResidentRecord.load(tag).birthDay);
    }

    @Test
    void pensionAccruesOncePerCalendarDayAndCannotBeDuplicatedByReload() {
        var town = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
        var id = join(town, 1, Profession.PENSIONER).id;
        assertEquals(240, Pensions.retirementAge(300));
        assertTrue(town.pensions.accrue(id, Profession.FARMER, 240, 100));
        assertFalse(town.pensions.accrue(id, Profession.PENSIONER, 240, 100));
        assertEquals(100L, town.pensions.debt());
        var loaded = Village.load(town.save());
        assertFalse(loaded.pensions.accrue(id, Profession.PENSIONER, 239, 100));
        assertTrue(loaded.pensions.accrue(id, Profession.PENSIONER, 244, 100));
        assertEquals(500L, loaded.pensions.debt());
        assertEquals(Profession.FARMER, loaded.pensions.formerTrade(id));
        loaded.removeResident(id);
        assertEquals(0, loaded.pensions.debt());
    }

    @Test
    void staggeredRestKeepsDayAndNightWatchesCovered() {
        for (int count = 1; count <= 20; count++) {
            var town = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
            for (int i = 0; i < count; i++) join(town, i, Profession.GUARD);
            town.week.refresh(0, 0);
            for (int start = 0; start < 21; start += 7) {
                var offGuards = new HashSet<UUID>();
                for (int day = start; day < start + 7; day++) {
                    int resting = 0;
                    var watches = EnumSet.noneOf(ResidentRoutine.GuardShift.class);
                    for (var id : town.roster.keySet()) {
                        if (town.week.off(id, day)) {
                            assertTrue(offGuards.add(id));
                            resting++;
                        } else watches.add(town.week.watch(id, day));
                    }
                    assertTrue(resting <= Math.ceilDiv(count, 7));
                    assertTrue(watches.contains(ResidentRoutine.GuardShift.DAY));
                    if (count > 1) assertTrue(watches.contains(ResidentRoutine.GuardShift.NIGHT));
                }
                assertEquals(count < 3 ? 0 : count, offGuards.size());
            }
        }
    }

    @Test
    void coworkersHaveDifferentDaysAcrossTwoSitesAndReload() {
        var town = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
        var workers = new ArrayList<UUID>();
        for (int i = 0; i < 7; i++) {
            var id = join(town, i, Profession.FARMER).id;
            workers.add(id);
            town.farms.assignHire(id, (long) (i % 2));
        }
        var loaded = Village.load(town.save());
        loaded.week.refresh(7, 0);
        town.week.refresh(7, 0);
        for (var id : workers) {
            var duties = loaded.week.preview(id, 7);
            assertEquals(town.week.preview(id, 7), duties);
            assertEquals(1, duties.substring(0, 7).chars().filter(c -> c == 'o').count());
        }
        for (int day = 7; day < 14; day++) {
            int rest = 0;
            for (var id : workers) if (loaded.week.off(id, day)) rest++;
            assertEquals(1, rest);
        }
    }
}
