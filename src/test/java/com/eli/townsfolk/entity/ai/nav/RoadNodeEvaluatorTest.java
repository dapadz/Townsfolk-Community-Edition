package com.eli.townsfolk.entity.ai.nav;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class RoadNodeEvaluatorTest {
    @Test
    void timeBudgetLeavesShortTripsAloneAndResetsBetweenTicks() {
        var budget = new RoadPathNavigation.SearchBudget();
        assertTrue(budget.mayStart(27));
        budget.elapsed = 100_000_000L;
        for (int i = 0; i < 50; i++) {
            assertTrue(budget.mayStart(27));
            budget.charge(20, false);
        }
        budget.charge(1500, true);
        assertFalse(budget.mayStart(27));
        assertTrue(budget.mayStart(28));
        for (int i = 0; i < 5; i++) budget.charge(6144, true);
        assertFalse(budget.mayStart(28));
        assertTrue(budget.mayStart(29));
    }

    @Test
    void laterResidentsGetATurnWhenTheSameWalkerExhaustsTheBudget() {
        var budget = new RoadPathNavigation.SearchBudget();
        assertTrue(budget.mayStart(20, Long.MIN_VALUE, 1));
        budget.charge(6144, true);
        budget.elapsed = 15_000_000L;
        assertFalse(budget.mayStart(20, Long.MIN_VALUE, 2));
        assertFalse(budget.mayStart(22, 20, 1));
        assertTrue(budget.mayStart(22, Long.MIN_VALUE, 2));
        assertTrue(budget.mayStart(22, 22, 2), "A journey may still search its next segment");
        assertTrue(budget.mayStart(32, 20, 1));
    }

    @Test
    void nodesAcrossDistrictsAndFloorsKeepTheirOwnCoordinates() {
        RoadNodeEvaluator evaluator = new RoadNodeEvaluator();
        var start = evaluator.getNode(1, -48, -7);
        assertSame(start, evaluator.getNode(1, -48, -7));
        assertNotSame(start, evaluator.getNode(129, -48, -7));
        assertNotSame(start, evaluator.getNode(1, 208, -7));
    }
}
