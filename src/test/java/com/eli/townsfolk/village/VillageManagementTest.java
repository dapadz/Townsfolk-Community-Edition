package com.eli.townsfolk.village;

import static org.junit.jupiter.api.Assertions.*;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.RussianNames;
import com.eli.townsfolk.village.economy.VillagePayroll;
import com.eli.townsfolk.village.work.WorkState;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

class VillageManagementTest {
    @Test
    void debtIsProportionalAndRoundingConservesMoney() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2), c = new UUID(0, 3);
        var shares = VillagePayroll.shares(Map.of(a, 100L, b, 200L, c, 300L), 101);
        assertEquals(101, shares.values().stream().mapToInt(Integer::intValue).sum());
        assertTrue(shares.get(a) < shares.get(b));
        assertTrue(shares.get(b) < shares.get(c));
        assertEquals(Map.of(), VillagePayroll.shares(Map.of(a, 100L), 0));
        assertEquals(100, VillagePayroll.shares(Map.of(a, 100L), 1000).get(a));
    }

    @Test
    void payrollSurvivesReloadWithoutResettingWorkOrLiabilities() {
        Village v = new Village(UUID.randomUUID(), "Тест", BlockPos.ZERO);
        UUID id = UUID.randomUUID();
        var a = v.payroll.account(id);
        a.earned = 400;
        a.paid = 150;
        a.debt = 250;
        a.lastTick = 1234;
        a.ticks = 120;
        a.remainder = 456;
        var loaded = Village.load(v.save()).payroll.account(id);
        assertEquals(250, loaded.debt);
        assertEquals(400, loaded.earned);
        assertEquals(1234, loaded.lastTick);
        assertEquals(120, loaded.ticks);
        assertEquals(456, loaded.remainder);
    }

    @Test
    void oldWorldHasEmptyPayrollAndRetainsManualAssignments() {
        Village v = new Village(UUID.randomUUID(), "Тест", BlockPos.ZERO);
        UUID id = UUID.randomUUID();
        v.farms.assign(id, 99L);
        var tag = v.save();
        tag.remove("Payroll");
        Village loaded = Village.load(tag);
        assertEquals(0, loaded.payroll.totalDebt());
        assertEquals(99, loaded.farms.get(id).building());
        assertTrue(loaded.farms.pinned(id));
    }

    @Test
    void stateClassificationDoesNotDependOnTranslatedText() {
        assertEquals(
                WorkState.BLOCKED,
                WorkState.message(Component.translatable("village.upgrade.blocked")));
        assertEquals(
                WorkState.NO_BED,
                WorkState.message(Component.translatable("village.upgrade.no_barracks")));
        for (WorkState state : WorkState.values())
            assertEquals(state, WorkState.message(state.label()));
        assertEquals(
                WorkState.IDLE,
                WorkState.message(Component.literal("cannot reach blocked no_work")));
    }

    @Test
    void newNamesIncludeStaceyAndPreserveForeignSurnames() {
        RandomSource random = RandomSource.create(42);
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 10000; i++) names.add(RussianNames.first(random, true));
        assertTrue(names.contains("Стейси"));
        assertTrue(names.contains("Анна"));
        assertEquals("Морган", RussianNames.surnameFor("Морган", true));
        assertEquals("Соколова", RussianNames.surnameFor("Соколов", true));
    }

    @Test
    void everyWorkingProfessionHasAnIncomeSource() {
        for (Profession p : Profession.values())
            if (p.isWorker()) {
                assertFalse(VillagePayroll.source(p).isBlank());
                if (VillagePayroll.service(p)) assertTrue(VillagePayroll.rate(p) > 0);
            }
    }
}
