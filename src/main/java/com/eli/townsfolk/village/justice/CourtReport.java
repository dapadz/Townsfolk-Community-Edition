package com.eli.townsfolk.village.justice;

import static com.eli.townsfolk.village.justice.VillageJustice.PREFIX;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.justice.JusticeCase.Stage;
import com.eli.townsfolk.village.justice.VillageJustice.Decision;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerLevel;

/** Builds the read-only court view and conceals unidentified suspects and their prior sentences. */
final class CourtReport {
    private final VillageJustice court;
    private final Village village;

    CourtReport(VillageJustice court, Village village) {
        this.court = court;
        this.village = village;
    }

    JsonArray rows(ServerLevel level, CourtDocket docket) {
        JsonArray rows = new JsonArray();
        docket.active.values().forEach(c -> rows.add(describe(level, c)));
        docket.history.forEach(c -> rows.add(describe(level, c)));
        return rows;
    }

    private JsonObject describe(ServerLevel level, JusticeCase c) {
        var row = new JsonObject();
        var resident = court.person(level, c.accused);
        boolean hidden = c.unidentified();
        String state =
                (c.state == Stage.SERVING || c.state == Stage.LIFE)
                                && resident != null
                                && resident.services.escaping
                        ? "escaped"
                        : c.state.key();
        BuildingType place = BuildingType.byKey(c.location);
        row.addProperty("id", c.id.toString());
        row.addProperty("accused", hidden ? "" : c.accused.toString());
        row.addProperty("name", hidden ? "" : c.name);
        row.addProperty("hidden", hidden);
        row.addProperty("witnesses", c.witnesses);
        row.addProperty("searches", c.searches);
        row.addProperty("dog", c.dog);
        row.addProperty("patrol", c.patrol);
        row.addProperty("shifts", c.shifts);
        row.addProperty("revised", c.revised);
        var decisions = new JsonArray();
        if (!hidden && !c.state.closed() && resident != null)
            for (Decision decision : Decision.values())
                if (court.allowed(c, resident, decision)) decisions.add(decision.ordinal());
        row.add("decisions", decisions);
        row.addProperty("victim", c.victim == null ? "" : c.victim.toString());
        row.addProperty("victimName", c.victimName);
        var officer = c.state.closed() ? null : court.assignedOfficer(level, c.accused);
        row.addProperty(
                "officer",
                officer == null
                        ? c.officerId == null ? "" : c.officerId.toString()
                        : officer.getUUID().toString());
        row.addProperty("officerName", officer == null ? c.officerName : officer.getFullName());
        var courtroom = c.state == Stage.REVIEW ? village.nearest(BuildingType.COURT, c.at) : null;
        row.addProperty(
                "source",
                c.state == Stage.REVIEW
                        ? (courtroom == null ? village.townHallFrame : courtroom.framePos).asLong()
                        : c.source);
        row.addProperty("judgeId", c.judgeId == null ? "" : c.judgeId.toString());
        row.addProperty("judge", c.judge);
        row.addProperty("crimeId", c.crime.key());
        row.addProperty("stateId", state);
        row.add(
                "crime",
                Text.json(c.crime == Crime.NONE ? Text.t(PREFIX + "legacy") : c.crime.displayName));
        row.add("state", Text.json(Text.t(PREFIX + "state." + state)));
        row.addProperty("day", c.day);
        row.addProperty("until", c.until);
        row.addProperty("damage", c.damage);
        row.addProperty("repaid", c.repaid);
        row.addProperty("fine", c.fine);
        row.addProperty("paid", c.paid);
        row.addProperty("served", hidden ? 0 : court.served(c.accused));
        row.addProperty("criminalTerms", hidden ? 0 : court.criminalTerms(c.accused));
        row.addProperty(
                "decide",
                c.state == Stage.HELD
                        && !c.automatic
                        && resident != null
                        && resident.isAwaitingJudgement());
        row.addProperty("automatic", c.automatic);
        row.add("place", Text.json(place == null ? Text.t(PREFIX + "outside") : place.displayName));
        row.addProperty("x", c.at.getX());
        row.addProperty("y", c.at.getY());
        row.addProperty("z", c.at.getZ());
        return row;
    }
}
