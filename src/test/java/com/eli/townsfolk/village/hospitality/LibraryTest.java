package com.eli.townsfolk.village.hospitality;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

class LibraryTest {
    private static Building library() {
        return new Building(
                BuildingType.LIBRARY,
                BlockPos.ZERO,
                BlockPos.ZERO,
                Direction.WEST,
                new BoundingBox(BlockPos.ZERO),
                true);
    }

    @Test
    void oldLibraryDefaultsAndOvernightHoursSurviveRescan() {
        var b = library();
        var legacy = b.save();
        legacy.remove("Library");
        b = Building.load(legacy);
        assertFalse(b.library.open(1999L, false));
        assertTrue(b.library.open(2000L, true));
        assertFalse(b.library.open(15000L, true));
        assertFalse(b.library.configure("library_children", 2));
        assertFalse(b.library.configure("library_start", 24));
        assertFalse(b.library.configure("library_end", -1));
        assertTrue(b.library.configure("library_start", 19));
        assertTrue(b.library.configure("library_end", 2));
        assertTrue(b.library.configure("library_children", 0));
        var rescanned = library();
        rescanned.copySettings(Building.load(b.save()));
        assertTrue(rescanned.library.open(17500, false));
        assertFalse(rescanned.library.open(17500, true));
        assertTrue(rescanned.library.open(19000, false));
        assertFalse(rescanned.library.open(20000, false));
        assertTrue(rescanned.library.configure("library_end", 19));
        assertTrue(rescanned.library.open(0, false));
    }

    @Test
    void intellectChangesPreferenceWithoutDisablingVisitsAtTheCap() {
        assertTrue(Library.interest(1) > 0);
        for (int i = 1; i < 20; i++) assertTrue(Library.interest(i) <= Library.interest(i + 1));
        for (int i : new int[] {5, 10, 15})
            assertTrue(Library.interest(i) < Library.interest(i + 1));
        assertEquals(72, Library.interest(20));
    }
}
