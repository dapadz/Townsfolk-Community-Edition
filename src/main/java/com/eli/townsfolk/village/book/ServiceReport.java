package com.eli.townsfolk.village.book;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import net.minecraft.network.chat.Component;

/** Prepares village service statistics for presentation in the book. */
public final class ServiceReport {
    private ServiceReport() {}

    public static Component status(TownsfolkEntity folk) {
        var result = Component.empty();
        long now = folk.level().getDayTime();
        if (folk.services.protectedFromFever(now))
            result.append(
                    Text.t(
                            "text.townsfolk.services.protected",
                            (folk.services.treatedUntil - now + 1199) / 1200));
        Village village = folk.getVillage();
        ResourceLoan loan = village == null ? null : village.resourceLoans.get(folk.getUUID());
        if (loan != null && loan.balance > 0) {
            if (!result.getSiblings().isEmpty()) result.append(" · ");
            result.append(
                    Text.t(
                            "text.townsfolk.services.debt",
                            Economy.format(loan.balance),
                            loan.dueDay + 1));
        }
        if (folk.getProfession().hasServiceSupplies()) {
            int count = WorkSupplies.count(folk.services.supplies, s -> !s.isEmpty());
            if (count > 0) {
                if (!result.getSiblings().isEmpty()) result.append(" · ");
                result.append(Text.t("text.townsfolk.services.supplies", count));
            }
        }
        return result;
    }
}
