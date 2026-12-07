package com.eli.townsfolk.village.hospitality;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class EveningPolicyTest {
    private static ResidentRecord enlist(Village village, int number) {
        var record = new ResidentRecord();
        record.id = new UUID(0, number);
        record.profession = Profession.GUARD.key();
        record.level = 1;
        record.name = "Guard " + number;
        record.position = BlockPos.ZERO;
        record.status = "";
        village.roster.put(record.id, record);
        return record;
    }

    @Test
    void guardCycleAndPromotionUseTheWholeRosterIncludingUnloadedGuards() {
        var v = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
        var a = enlist(v, 1);
        var b = enlist(v, 2);
        var c = enlist(v, 3);
        assertNull(v.captain());
        b.level = c.level = 2;
        c.experience = 75;
        b.experience = 72;
        assertEquals(c.id, v.captain().id);
        var loaded = Village.load(v.save());
        assertEquals(c.id, loaded.captain().id);
        for (int day = 0; day < 6; day++) {
            var shifts = EnumSet.noneOf(ResidentRoutine.GuardShift.class);
            for (var id : loaded.roster.keySet()) {
                var shift = loaded.guardShift(id, day);
                assertTrue(shifts.add(shift));
                assertEquals(v.guardShift(id, day), shift);
                if (shift == ResidentRoutine.GuardShift.NIGHT)
                    assertEquals(ResidentRoutine.GuardShift.RELIEF, loaded.guardShift(id, day + 1));
            }
            assertEquals(3, shifts.size());
        }
        loaded.removeResident(c.id);
        assertEquals(b.id, loaded.captain().id);
        assertNotEquals(loaded.guardShift(b.id, 0), loaded.guardShift(a.id, 0));
        assertEquals(loaded.guardShift(a.id, 0), loaded.guardShift(a.id, 1));
    }

    @Test
    void mealsAreStaggeredWithSeveralPatrolsPerShift() {
        var v = new Village(UUID.randomUUID(), "Test", BlockPos.ZERO);
        for (int i = 1; i <= 6; i++) enlist(v, i);
        for (int i = 1; i <= 3; i++) {
            var one = new UUID(0, i);
            var two = new UUID(0, i + 3);
            assertEquals(v.guardShift(one, 7), v.guardShift(two, 7));
            assertEquals(2000, Math.abs(v.mealOffset(one) - v.mealOffset(two)));
        }
    }

    @Test
    void settingsAreBoundedPerVenueAndPersist() {
        var restaurant = new VenuePolicy(BuildingType.FAMILY_INN);
        assertFalse(restaurant.configure("alcohol", 1));
        assertFalse(restaurant.configure("lodging", 1));
        assertFalse(restaurant.alcohol());
        assertFalse(restaurant.describe().has("alcohol"));
        assertFalse(new VenuePolicy(BuildingType.PUB).configure("lodging", 1));
        assertFalse(new VenuePolicy(BuildingType.COURT).configure("autoHire", 0));
        var inn = new VenuePolicy(BuildingType.INN);
        assertTrue(inn.lodging());
        assertFalse(inn.configure("capacity", Long.MAX_VALUE));
        assertFalse(inn.configure("markup", -1));
        assertFalse(inn.configure("markup", 101));
        assertFalse(inn.configure("events", 2));
        assertFalse(inn.configure("unknown", 1));
        assertTrue(inn.configure("capacity", 15));
        assertTrue(inn.configure("markup", 70));
        assertTrue(inn.configure("events", 0));
        assertTrue(inn.configure("autoHire", 0));
        assertTrue(inn.configure("lodging", 0));
        var loaded = new VenuePolicy(BuildingType.INN);
        loaded.load(inn.save());
        assertEquals(inn.describe(), loaded.describe());
        assertEquals(0, restaurant.capacity());
        assertTrue(restaurant.events());
    }
}
