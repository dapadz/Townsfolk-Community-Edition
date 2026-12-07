package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.Building;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.level.ServerLevel;

/** A model is chosen only at burial or by an explicit style update, never on a load or move. */
final class GraveModels {
    private static final int[] WEIGHTS = {30, 15, 20, 20, 10, 5};

    private GraveModels() {}

    static int burial(
            ServerLevel level, Parish parish, Building yard, Memorial m, GravePlan.Plot plot) {
        var settings = parish.settings(yard);
        if (settings.mode() == 0) return settings.style();
        var nearby = new LinkedHashMap<Memorial, Integer>();
        for (var other : parish.entries.values())
            if (other != m
                    && other.buried
                    && yard.framePos.equals(other.yard)
                    && parish.matches(level, other))
                nearby.put(
                        other,
                        level.getBlockState(other.plot.head()).getValue(GravestoneBlock.STYLE));
        return select(parish, m, plot, settings, nearby);
    }

    static int select(
            Parish parish,
            Memorial m,
            GravePlan.Plot plot,
            GraveSettings settings,
            Map<Memorial, Integer> placed) {
        if (settings.mode() == 0) return settings.style();
        if (settings.mode() == 2) {
            for (var item : placed.entrySet())
                if (parish.spouses(m.person, item.getKey().person)
                        && settings.permits(item.getValue())) return item.getValue();
            var person = parish.village.historyFamily.person(m.person);
            if (person != null) {
                if (Profession.PRIEST.key().equals(person.profession) && settings.permits(2))
                    return 2;
                if ((Profession.MAYOR.key().equals(person.profession) || person.level >= 10)
                        && settings.permits(5)) return 5;
                if (person.spouse != null && settings.permits(4)) return 4;
            }
        }
        int[] weights = WEIGHTS.clone();
        for (var item : placed.entrySet()) {
            var other = item.getKey().plot;
            if (other != null
                    && other.facing() == plot.facing()
                    && other.head().distSqr(plot.head()) <= 16) {
                int i = item.getValue();
                weights[i] = Math.max(1, weights[i] / 5);
            }
        }
        int total = 0;
        for (int i = 0; i < weights.length; i++) if (settings.permits(i)) total += weights[i];
        int roll =
                new Random(m.person.getMostSignificantBits() ^ m.person.getLeastSignificantBits())
                        .nextInt(total);
        for (int i = 0; i < weights.length; i++)
            if (settings.permits(i) && (roll -= weights[i]) < 0) return i;
        throw new IllegalStateException("Empty grave model selection");
    }
}
