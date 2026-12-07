package com.eli.townsfolk.village.economy;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class FoodLoanTest {
    @Test
    void cashLoanSurvivesSavingAndCanLeadToOnlyOneSentence() {
        UUID borrower = UUID.randomUUID(), banker = UUID.randomUUID();
        ResourceLoan loan = ResourceLoan.load(ResourceLoan.cash(borrower, banker, 123, 10).save());
        assertTrue(loan.isCash());
        assertEquals(borrower, loan.borrower);
        assertEquals(banker, loan.lender);
        assertEquals(123, loan.bank);
        assertEquals(315, loan.balance);
        assertEquals(15, loan.fee);
        assertEquals(0, loan.payableItems(100));
        assertFalse(loan.requiresDetention(16));
        assertFalse(loan.requiresDetention(17));
        assertFalse(loan.delinquent(19));
        assertTrue(loan.delinquent(20));
        loan.judged = true;
        assertTrue(ResourceLoan.load(loan.save()).requiresDetention(20));
        loan.sentenced = true;
        assertFalse(ResourceLoan.load(loan.save()).requiresDetention(40));
    }

    @Test
    void paidLoansAndExistingBankersMaterialLoansAreUnaffected() {
        UUID borrower = UUID.randomUUID(), banker = UUID.randomUUID();
        ResourceLoan cash = ResourceLoan.cash(borrower, banker, 123, 1);
        assertEquals(315, cash.payMoney(500));
        assertFalse(cash.requiresDetention(8));
        ResourceLoan goods = new ResourceLoan(borrower, "minecraft:wheat", 3, 10, 1);
        goods.priceService(banker, 123);
        var oldSave = goods.save();
        oldSave.remove("Cash");
        ResourceLoan restored = ResourceLoan.load(oldSave);
        assertFalse(restored.isCash());
        assertEquals(3, restored.payableItems(3));
        assertFalse(restored.requiresDetention(8));
    }
}
