package com.eli.townsfolk.village.security;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.security.DefenseOrder.Kind;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class DefenseOrderTest {
    @Test
    void automaticStrengthIsBounded() {
        assertEquals(0, CityDefense.automaticDogs(0));
        assertEquals(1, CityDefense.automaticDogs(1));
        assertEquals(2, CityDefense.automaticDogs(4));
        assertEquals(0, CityDefense.automaticGolems(21));
        assertEquals(1, CityDefense.automaticGolems(22));
        assertEquals(32, CityDefense.automaticGolems(10000));
    }

    @Test
    void noProgressForTimeSpentUnloaded() {
        UUID id = UUID.randomUUID();
        var order = new DefenseOrder(Kind.DOG, 43, 1100, id);
        assertFalse(order.advance(1600));
        var loaded = DefenseOrder.read(Kind.DOG, order.save());
        assertNotNull(loaded);
        assertEquals(1600, loaded.worked);
        assertEquals(id, loaded.wolf);
        assertFalse(loaded.advance(10399));
        assertTrue(loaded.advance(1));
        assertNull(DefenseOrder.read(Kind.GOLEM, order.save()));
    }

    @Test
    void oldVillageDefaultsAndCancellationAreSafe() {
        var defense = new Village(UUID.randomUUID(), "Guard", BlockPos.ZERO).defense;
        defense.load(new CompoundTag());
        assertEquals(-1, defense.save().getInt("Dogs"));
        UUID wolf = UUID.randomUUID();
        var tag = defense.save();
        tag.putInt("Dogs", 1);
        tag.put("DOG", new DefenseOrder(Kind.DOG, 15, 1100, wolf).save());
        tag.put("GOLEM", new DefenseOrder(Kind.GOLEM, 30, 2400, null).save());
        defense.load(tag);
        assertTrue(defense.training(wolf));
        assertEquals(3500, defense.reserved());
        assertFalse(defense.configure("guard_dogs", wolf, -2));
        assertFalse(defense.configure("city_golems", wolf, Long.MAX_VALUE));
        assertFalse(defense.configure("golem_post", wolf, 15));
        assertTrue(defense.configure("guard_dogs", wolf, 0));
        assertFalse(defense.training(wolf));
        assertEquals(2400, defense.reserved());
        assertTrue(defense.configure("city_golems", wolf, 0));
        assertEquals(0, defense.reserved());
    }
}
