package com.eli.townsfolk.village.justice;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.village.justice.CityLaws.Penalty;
import com.eli.townsfolk.village.justice.CityLaws.Preset;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class CityLawsTest {
    @Test
    void oldTownsDefaultToReviewWithoutAutomaticExecution() {
        var laws = new CityLaws();
        laws.apply(Preset.STRICT);
        laws.load(new CompoundTag());
        assertEquals(Preset.STANDARD, laws.preset());
        assertFalse(laws.automatic());
        assertEquals(Penalty.REVIEW, laws.penalty(Crime.MURDER));
        assertEquals(Penalty.FINE, laws.penalty(Crime.DISORDER));
    }

    @Test
    void eachProfileIsConsistentAndCustomPenaltiesRoundTrip() {
        var rules = new CityLaws();
        for (var profile : Preset.values()) {
            rules.apply(profile);
            for (var crime : Crime.values())
                if (crime != Crime.NONE)
                    assertTrue(CityLaws.choices(crime).contains(rules.penalty(crime)));
        }
        assertFalse(rules.change(Crime.DEBT, Penalty.EXILE));
        assertFalse(rules.change(Crime.PICKPOCKET, Penalty.LIFE));
        assertFalse(rules.change(Crime.MURDER, Penalty.WARNING));
        assertTrue(rules.change(Crime.DEBT, Penalty.EXTENSION));
        assertTrue(rules.change(Crime.THEFT, Penalty.SERVICE));
        rules.automatic(false);
        var copy = new CityLaws();
        copy.load(rules.save());
        assertEquals(Preset.CUSTOM, copy.preset());
        assertEquals(rules.report(), copy.report());
        var invalid = rules.save();
        invalid.putString("debt", "LIFE");
        invalid.putString("murder", "OBSOLETE");
        copy.load(invalid);
        assertEquals(Penalty.CUSTODY, copy.penalty(Crime.DEBT));
        assertEquals(Penalty.REVIEW, copy.penalty(Crime.MURDER));
    }
}
