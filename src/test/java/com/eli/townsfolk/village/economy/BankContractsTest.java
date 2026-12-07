package com.eli.townsfolk.village.economy;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class BankContractsTest {
    @Test
    void contractTermsAndCommissionSurvivePartialRepaymentAndReload() {
        var goods = new ResourceLoan(UUID.randomUUID(), "minecraft:iron_ingot", 4, 25, 4);
        goods.sign(UUID.randomUUID(), 15, 5, 10);
        assertEquals(9, goods.dueDay);
        assertEquals(110, goods.balance);
        assertEquals(10, goods.fee);
        assertEquals(0, Bank.installment(goods, 5, 65));
        goods.received(50);
        assertEquals(22, Bank.installment(goods, 5, 65));
        assertEquals(5, Bank.installment(goods, 5, 5));
        assertEquals(110, Bank.installment(goods, 5, 110));
        assertEquals(35, goods.payMoney(35));
        var restored = ResourceLoan.load(goods.save());
        assertEquals(9, restored.dueDay);
        assertEquals(15, restored.earnings());
        assertEquals(10, restored.fee);
        assertEquals(2, restored.payableItems(4));
        assertEquals(70, restored.payMoney(70));
        assertEquals(5, restored.balance);
        assertEquals(5, restored.fee);
        assertEquals(5, restored.payMoney(100));
        assertEquals(0, restored.fee);
        assertEquals(0, restored.payMoney(1));
    }

    @Test
    void firstThreeJoblessDaysAndEveryObservedSickDayAreDeferredExactlyOnce() {
        ResourceLoan loan = ResourceLoan.cash(UUID.randomUUID(), UUID.randomUUID(), 22, 10);
        assertTrue(loan.postpone(11, true, true));
        loan = ResourceLoan.load(loan.save());
        assertFalse(loan.postpone(11, true, true));
        assertTrue(loan.postpone(12, false, true));
        assertTrue(loan.postpone(13, false, true));
        assertTrue(loan.postpone(14, false, true));
        loan = ResourceLoan.load(loan.save());
        assertFalse(loan.postpone(15, false, true));
        assertTrue(loan.postpone(16, true, false));
        assertEquals(22, loan.dueDay);
        assertFalse(loan.delinquent(24));
        assertTrue(loan.delinquent(25));
        assertFalse(loan.requiresDetention(25));
        loan.lastPaymentDay = 24;
        assertFalse(loan.delinquent(25));
    }

    @Test
    void oldLoansRetainOriginalTermsAndNeverAssumeACourtOrder() {
        var old = ResourceLoan.cash(UUID.randomUUID(), UUID.randomUUID(), 14, 1).save();
        old.remove("Purpose");
        old.remove("Due");
        old.remove("Pause");
        old.remove("Judged");
        var restored = ResourceLoan.load(old);
        assertEquals(ResourceLoan.Kind.FOOD, restored.kind);
        assertEquals(8, restored.dueDay);
        assertEquals(315, restored.balance);
        assertFalse(restored.requiresDetention(27));
    }

    @Test
    void rollingWeekCountsOnlyRealizedFees() {
        var office = new BankAccounts.Branch();
        office.profit(8, 15);
        office.profit(8, 5);
        office.profit(14, 3);
        assertEquals(23, office.week(14));
        assertEquals(3, office.week(15));
        assertEquals(0, office.week(21));
    }
}
