package com.eli.townsfolk.entity.resident;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

/** Regression checks for family links in legacy and current resident saves. */
class ResidentFamilyTest {
    @Test
    void dayMinusOneIsAmbiguousOnlyInLegacySaves() {
        var family = new ResidentFamily();
        var legacy = new CompoundTag();
        legacy.putLong("BirthDay", -1);
        family.load(legacy);
        assertEquals(-1, family.ageDays(3));

        family.setBirthDay(-1);
        var saved = new CompoundTag();
        family.save(saved);
        assertTrue(saved.getBoolean("BirthKnown"));
        var restored = new ResidentFamily();
        restored.load(saved);
        assertEquals(4, restored.ageDays(3));
    }

    @Test
    void householdLinksAndCooldownSurviveReload() {
        var family = new ResidentFamily();
        UUID partner = UUID.randomUUID(), father = UUID.randomUUID(), mother = UUID.randomUUID();
        UUID child = UUID.randomUUID();
        family.linkSpouse(partner, "Ольга");
        family.setParents(father, mother);
        family.addChild(child);
        family.addChild(child);
        family.startCooldown(5000, RandomSource.create(42));
        var tag = new CompoundTag();
        family.save(tag);
        var restored = new ResidentFamily();
        restored.load(tag);
        assertEquals(partner, restored.spouse());
        assertEquals("Ольга", restored.spouseName());
        assertEquals(father, restored.father());
        assertEquals(mother, restored.mother());
        assertEquals(List.of(child), restored.children());
        long due = tag.getLong("BreedCooldown");
        assertTrue(due >= 17000 && due < 23000);
        assertFalse(restored.readyAt(due - 1));
        assertTrue(restored.readyAt(due));

        restored.widow();
        assertNull(restored.spouse());
        assertEquals("", restored.spouseName());
        assertTrue(restored.hasKin());
        restored.load(new CompoundTag());
        assertFalse(restored.hasKin());
    }

    @Test
    void localLinksWorkWithoutTheVillageFamilyTree() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), mother = UUID.randomUUID();
        var first = new ResidentFamily();
        var second = new ResidentFamily();
        assertFalse(first.related(a, second, b));
        first.setParents(UUID.randomUUID(), mother);
        second.setParents(UUID.randomUUID(), mother);
        assertTrue(first.related(a, second, b));
        var parent = new ResidentFamily();
        assertTrue(first.related(a, parent, mother));
        assertTrue(parent.related(mother, first, a));
        parent.addChild(b);
        assertTrue(parent.related(mother, new ResidentFamily(), b));
    }
}
