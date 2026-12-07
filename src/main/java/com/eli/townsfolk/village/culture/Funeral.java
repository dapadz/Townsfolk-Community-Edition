package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.work.VillageAgenda;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Coordinates the memorial service for a deceased resident. */
public final class Funeral {
    private Funeral() {}

    public static void hold(
            ServerLevel level, Village village, TownsfolkEntity resident, Component message) {
        if (village.historyFamily.departed(resident.getUUID())) return;
        long day = Calendar.day(level);
        HashSet<UUID> ids = new HashSet<>();

        for (TownsfolkEntity currentResident : village.residents()) {
            if (currentResident != resident
                    && currentResident.isAlive()
                    && Events.close(village, currentResident, resident)) {
                ids.add(currentResident.getUUID());
            }
        }

        List<UUID> heirs = village.historyFamily.moneyHeirs(resident);
        int cash =
                Math.max(0, resident.getPurse())
                        + village.historyFamily.unsettledLegacy(resident.getUUID());
        int wealth = village.bankAccounts.estate(day, resident, heirs, cash);
        List<UUID> ids2 = village.historyFamily.heirs(resident);
        village.historyFamily.deceased(level, resident, day, ids2);
        var message2 = settle(level, village, resident, heirs, wealth);
        long service = day + 1;
        boolean reserved = village.parish.reserve(level, resident, message, ids, service);
        // Keep today's procession and its guest list intact, even if a second death occurs.
        if (village.funeralDay != day || Text.isEmpty(village.funeralFor))
            activate(village, service);
        mourn(village, resident, ids2);
        Component notice = message;
        if (!reserved)
            notice =
                    Text.join(
                            notice,
                            " ",
                            Text.t(
                                    village.has(BuildingType.GRAVEYARD)
                                            ? "village.parish.waiting"
                                            : "text.townsfolk.funeral.no_graveyard"));
        if (!Text.isEmpty(message2)) notice = Text.join(notice, " ", message2);
        notice =
                Text.join(
                        notice,
                        " ",
                        Text.t(
                                "village.parish.farewellNotice",
                                Calendar.describe(service),
                                VillageAgenda.time(Events.funeralWindow(village)[0])),
                        " ",
                        place(village, service));
        announce(level, village, notice);
    }

    static void activate(Village village, long day) {
        Component names = names(village, day);
        if (Text.isEmpty(names)) return;
        village.funeralDay = day;
        village.funeralFor = names;
        village.funeralMourners.clear();
        for (var entry : village.parish.entries.values())
            if (entry.service == day) village.funeralMourners.addAll(entry.mourners);
        Events.invalidate(village);
    }

    public static Component names(Village village, long day) {
        Component names = Component.empty();
        for (var entry : village.parish.entries.values())
            if (entry.service == day) {
                var person = village.historyFamily.person(entry.person);
                if (person != null)
                    names =
                            Text.isEmpty(names)
                                    ? Component.literal(person.name)
                                    : Text.t(
                                            "text.townsfolk.funeral.s_and_s.6a0f4e",
                                            names,
                                            person.name);
            }
        return Text.isEmpty(names) && village.funeralDay == day ? village.funeralFor : names;
    }

    public static Component place(Village village, long day) {
        boolean grave =
                village.parish.entries.values().stream()
                        .anyMatch(m -> m.service == day && m.plot != null);
        if (village.has(BuildingType.CHURCH))
            return Text.t(grave ? "village.parish.itinerary" : "village.agenda.place.church");
        return Text.t(
                village.has(BuildingType.GRAVEYARD)
                        ? "village.agenda.place.graveyard"
                        : "village.agenda.square");
    }

    private static Component settle(
            ServerLevel level,
            Village village,
            TownsfolkEntity deceased,
            List<UUID> heirs,
            int wealth) {
        deceased.clearPurse();
        long day = Calendar.day(level);
        if (heirs.isEmpty()) {
            if (wealth == 0) return Component.empty();
            village.earn(level, wealth);
            village.record(
                    day,
                    VillageEvent.Kind.DEATH,
                    Text.t(
                            "text.townsfolk.funeral.s_left_s_emeralds_to_the_village.5c542c",
                            deceased.getFullName(),
                            Economy.format(wealth)));
            return Text.t(
                    "text.townsfolk.funeral.their_s_emeralds_pass_to_the_village.4f55b9",
                    Economy.format(wealth));
        }
        for (int i = 0; i < heirs.size(); i++) {
            UUID id = heirs.get(i);
            int share = wealth / heirs.size() + (i < wealth % heirs.size() ? 1 : 0);
            village.historyFamily.creditLater(id, share);
            if (level.getEntity(id) instanceof TownsfolkEntity heir && heir.isAlive())
                village.historyFamily.reconcile(heir);
        }
        if (wealth == 0) return Component.empty();
        Object name =
                heirs.size() == 1
                        ? village.roster.get(heirs.getFirst()).name
                        : Text.t("text.townsfolk.funeral.s_of_their_family.247a58", heirs.size());
        village.record(
                day,
                VillageEvent.Kind.DEATH,
                Text.t(
                        "text.townsfolk.funeral.s_left_s_emeralds_to_s.64f14a",
                        deceased.getFullName(),
                        Economy.format(wealth),
                        name));
        return Text.t(
                "text.townsfolk.funeral.their_s_emeralds_pass_to_s.25d2a6",
                Economy.format(wealth),
                name);
    }

    private static void mourn(Village village, TownsfolkEntity resident, List<UUID> ids) {
        for (TownsfolkEntity currentResident : village.residents()) {
            if (currentResident != resident && currentResident.isAlive()) {
                boolean enabled =
                        ids.contains(currentResident.getUUID())
                                || resident.isRelatedTo(currentResident)
                                || currentResident.getUUID().equals(resident.getSpouse());
                currentResident.addHappiness(enabled ? -25 : -4);
                currentResident.think(Thought.MOURNING, enabled ? 6000 : 2400);
                currentResident.forget(resident.getUUID());
            }
        }
    }

    private static void announce(ServerLevel level, Village village, Component message) {
        VillageManager.get(level).announce(village, message);
    }
}
