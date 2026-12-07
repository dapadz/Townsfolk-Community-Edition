package com.eli.townsfolk.village.justice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * Persists open cases, the archive, criminal terms and laws. Transient arrest assignments are
 * excluded.
 */
final class CourtDocket {
    final Map<UUID, JusticeCase> active = new LinkedHashMap<>();
    final List<JusticeCase> history = new ArrayList<>();
    final Map<UUID, Integer> terms = new HashMap<>();
    final Map<UUID, Integer> criminalTerms = new HashMap<>();
    final CityLaws laws = new CityLaws();

    public CompoundTag save() {
        var tag = new CompoundTag();
        var counts = new ListTag();
        terms.forEach(
                (id, n) -> {
                    var row = new CompoundTag();
                    row.putUUID("Resident", id);
                    row.putInt("Terms", n);
                    row.putInt("CriminalTerms", criminalTerms.getOrDefault(id, 0));
                    counts.add(row);
                });
        tag.put("Terms", counts);
        tag.put("Laws", laws.save());
        var cases = new ListTag();
        active.values().forEach(c -> cases.add(c.save()));
        history.forEach(c -> cases.add(c.save()));
        tag.put("Cases", cases);
        return tag;
    }

    public void load(CompoundTag tag) {
        active.clear();
        history.clear();
        terms.clear();
        criminalTerms.clear();
        laws.load(tag.getCompound("Laws"));
        // Convictions in old saves include fine-only cases and omit debt. Never infer terms from
        // them.
        for (var raw : tag.getList("Terms", 10)) {
            var row = (CompoundTag) raw;
            if (!row.hasUUID("Resident")) continue;
            UUID id = row.getUUID("Resident");
            int total = Math.max(0, row.getInt("Terms"));
            terms.put(id, total);
            // Old totals mix civil and criminal cases. Never risk counting a debt as a crime.
            criminalTerms.put(id, Math.clamp(row.getInt("CriminalTerms"), 0, total));
        }
        Set<UUID> seen = new HashSet<>();
        for (var raw : tag.getList("Cases", 10)) {
            JusticeCase c = JusticeCase.read((CompoundTag) raw);
            if (c == null || !seen.add(c.id)) continue;
            if (c.state.closed()) history.add(c);
            else active.putIfAbsent(c.accused, c);
        }
    }
}
