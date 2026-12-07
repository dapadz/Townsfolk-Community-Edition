package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.block.GraveBedBlock;
import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.network.book.VillageViewPayload;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.culture.GravePlan.Plot;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * One read-only proposal per player. Coordinates, ownership and assignments are always server-side.
 */
public final class GraveRenovation {
    private final Parish parish;
    private final Map<UUID, Offer> offers = new HashMap<>();

    private record Offer(long yard, long expires, UUID token, Plan plan) {}

    record Move(
            UUID person,
            Plot from,
            Plot to,
            boolean reserved,
            int style,
            int next,
            boolean personal) {
        boolean moves() {
            return !from.equals(to);
        }
    }

    record Plan(
            GraveSettings previous,
            GraveSettings settings,
            List<Move> moves,
            List<Plot> protectedStones,
            GravePlan.Grid grid,
            boolean marked,
            boolean damaged,
            int capacity) {
        boolean fits() {
            return !damaged && capacity >= moves.size();
        }
    }

    GraveRenovation(Parish parish) {
        this.parish = parish;
    }

    void clear() {
        offers.clear();
    }

    void edit(ServerPlayer player, Building yard, String action, UUID data) {
        var level = player.serverLevel();
        var result = new JsonObject();
        long key = yard.framePos.asLong(), tick = level.getGameTime();
        result.addProperty("gravePreview", key);
        result.addProperty("village", parish.village.id.toString());
        offers.values().removeIf(offer -> offer.expires < tick);
        if (!BuildingScanner.contentsLoaded(level, yard)) {
            result.addProperty("error", "unloaded");
        } else if (action.equals("grave_preview")) {
            var settings = GraveSettings.decode(data, !yard.stallSpots.isEmpty());
            if (settings == null) return;
            var proposal = plan(level, yard, settings);
            var offer = new Offer(key, tick + 6000, UUID.randomUUID(), proposal);
            offers.put(player.getUUID(), offer);
            result.addProperty("settings", data.toString());
            result.addProperty(
                    "direction",
                    settings.axis() == 0 && yard.stallSpots.isEmpty()
                            ? (yard.bounds.getXSpan() >= yard.bounds.getZSpan() ? 1 : 2)
                            : settings.axis());
            result.addProperty("token", offer.token.toString());
            describe(result, proposal);
        } else {
            var offer = offers.get(player.getUUID());
            if (offer == null || offer.yard != key || !offer.token.equals(data))
                result.addProperty("error", "changed");
            else {
                offers.remove(player.getUUID());
                boolean models = action.equals("grave_refresh");
                if (!apply(level, yard, offer.plan, models)) result.addProperty("error", "changed");
                else result.addProperty("done", models ? "refreshed" : "applied");
            }
        }
        VillageViewPayload.send(player, result.toString(), false);
    }

    /**
     * Do not adopt, move or remove an old stone here. Even blank and foreign markers count as
     * obstacles.
     */
    private static List<Plot> otherStones(
            ServerLevel level, Building yard, Set<BlockPos> participants) {
        var result = new ArrayList<Plot>();
        var seen = new HashSet<BlockPos>();
        for (var area : yard.areas()) {
            for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++)
                for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                    var chunk = level.getChunkSource().getChunkNow(x, z);
                    if (chunk == null) continue;
                    for (var be : chunk.getBlockEntities().values())
                        if (be instanceof GravestoneEntity stone) {
                            var p = stone.getBlockPos();
                            if (seen.add(p)
                                    && !participants.contains(p)
                                    && GravePlan.inside(yard, p)
                                    && stone.getBlockState().is(ModBlocks.GRAVESTONE.get()))
                                result.add(
                                        new Plot(
                                                p,
                                                stone.getBlockState()
                                                        .getValue(GravestoneBlock.FACING)));
                        }
                }
        }
        result.sort(Comparator.comparing(Plot::head));
        return result;
    }

    private boolean pair(ServerLevel level, Building yard, Memorial m) {
        var plot = m.plot;
        if (!GravePlan.inside(yard, plot.head())
                || !GravePlan.inside(yard, plot.foot())
                || !parish.matches(level, m)
                || !LoadedChunks.contains(level, plot.foot())) return false;
        var head = level.getBlockState(plot.head());
        var foot = level.getBlockState(plot.foot());
        return head.is(ModBlocks.GRAVESTONE.get())
                && head.getValue(GravestoneBlock.FACING) == plot.facing()
                && foot.is(ModBlocks.GRAVE_BED.get())
                && foot.getValue(GraveBedBlock.FACING) == plot.facing();
    }

    private Map<Memorial, Plot> assign(List<Memorial> people, List<Plot> slots, boolean family) {
        var assigned = new LinkedHashMap<Memorial, Plot>();
        var remaining = new ArrayList<>(people);
        var available = new ArrayList<>(slots);
        while (!remaining.isEmpty() && !available.isEmpty()) {
            var next = remaining.removeFirst();
            Plot chosen = available.getFirst();
            if (family) {
                var close =
                        assigned.keySet().stream()
                                .filter(m -> parish.family(next.person, m.person))
                                .min(
                                        Comparator.comparing(
                                                m -> !parish.spouses(next.person, m.person)))
                                .orElse(null);
                if (close != null) chosen = Parish.nearest(available, assigned.get(close));
                var relative =
                        remaining.stream()
                                .filter(m -> parish.family(next.person, m.person))
                                .min(
                                        Comparator.comparing(
                                                m -> !parish.spouses(next.person, m.person)))
                                .orElse(null);
                if (relative != null) {
                    remaining.remove(relative);
                    remaining.addFirst(relative);
                }
            }
            assigned.put(next, chosen);
            available.remove(chosen);
        }
        return assigned;
    }

    Plan plan(ServerLevel level, Building yard, GraveSettings settings) {
        var people = new ArrayList<Memorial>();
        var clear = new HashSet<BlockPos>();
        var styled = new LinkedHashMap<Memorial, Integer>();
        var current = new HashMap<Memorial, Integer>();
        int old = 0;
        boolean damaged = !BuildingScanner.contentsLoaded(level, yard);
        for (var m : parish.entries.values())
            if (yard.framePos.equals(m.yard) && m.plot != null) {
                if (m.legacy) {
                    old++;
                    continue;
                }
                people.add(m);
                if (!parish.village.historyFamily.departed(m.person)) damaged = true;
                if (!m.buried) {
                    if (!m.pending) damaged = true;
                    continue;
                }
                if (!pair(level, yard, m)
                        || !clear.add(m.plot.head())
                        || !clear.add(m.plot.foot())) {
                    damaged = true;
                    continue;
                }
                int style = level.getBlockState(m.plot.head()).getValue(GravestoneBlock.STYLE);
                current.put(m, style);
                if (m.personalStyle) styled.put(m, style);
            }
        var sites = GravePlan.grid(level, yard, List.of(), settings, clear);
        boolean marked = !yard.stallSpots.isEmpty();
        int capacity =
                marked
                        ? sites.free().size()
                        : Math.min(sites.free().size(), Math.max(0, settings.target() - old));
        boolean fits = !damaged && capacity >= people.size();
        var slots = sites.free().subList(0, capacity);
        Map<Memorial, Plot> assigned = fits ? assign(people, slots, settings.family()) : Map.of();
        var moves = new ArrayList<Move>();
        for (var m : people) {
            int before = current.getOrDefault(m, -1);
            // Model updates apply in the current layout, independently of any proposed move.
            int after = before;
            if (before >= 0 && !m.personalStyle) {
                after = GraveModels.select(parish, m, m.plot, settings, styled);
                styled.put(m, after);
            }
            moves.add(
                    new Move(
                            m.person,
                            m.plot,
                            assigned.getOrDefault(m, m.plot),
                            !m.buried,
                            before,
                            after,
                            m.personalStyle));
        }
        var free = slots.stream().filter(p -> !assigned.containsValue(p)).toList();
        return new Plan(
                parish.settings(yard),
                settings,
                moves,
                otherStones(level, yard, clear),
                new GravePlan.Grid(free, sites.blocked()),
                marked,
                damaged,
                capacity);
    }

    boolean apply(ServerLevel level, Building yard, Plan proposal, boolean models) {
        if (proposal.damaged
                || !models && !proposal.fits()
                || !BuildingScanner.contentsLoaded(level, yard)
                || !proposal.equals(plan(level, yard, proposal.settings))) return false;
        if (!GraveTransfer.write(level, proposal.moves, models)) return false;
        if (!models) for (var move : proposal.moves) parish.entries.get(move.person).plot = move.to;
        parish.commit(
                level,
                yard,
                models ? proposal.previous.withModels(proposal.settings) : proposal.settings);
        return true;
    }

    private static void describe(JsonObject result, Plan proposal) {
        var occupied = new JsonArray();
        for (var move : proposal.moves) {
            var row = Parish.point(move.to);
            row.addProperty("reserved", move.reserved);
            if (move.moves()) row.addProperty("from", move.from.head().asLong());
            if (move.style >= 0) row.addProperty("model", move.next);
            if (move.personal) row.addProperty("personal", true);
            occupied.add(row);
        }
        result.addProperty("capacity", proposal.capacity);
        result.addProperty("damaged", proposal.damaged);
        result.addProperty("fits", proposal.fits());
        result.addProperty("moved", proposal.moves.stream().filter(Move::moves).count());
        result.addProperty(
                "changed", proposal.moves.stream().filter(m -> m.style != m.next).count());
        result.addProperty("personal", proposal.moves.stream().filter(Move::personal).count());
        result.addProperty("reserved", proposal.moves.stream().filter(Move::reserved).count());
        result.addProperty("occupied", proposal.moves.stream().filter(m -> !m.reserved).count());
        result.addProperty("old", proposal.protectedStones.size());
        addGrid(
                result,
                occupied,
                proposal.grid,
                proposal.protectedStones,
                proposal.marked,
                proposal.settings);
    }

    public static JsonObject debug(ServerLevel level, Parish parish, Building yard) {
        var occupied = new JsonArray();
        var heads = new HashSet<BlockPos>();
        for (var m : parish.entries.values())
            if (yard.framePos.equals(m.yard) && m.plot != null && !m.legacy) {
                var row = Parish.point(m.plot);
                row.addProperty("reserved", !m.buried);
                occupied.add(row);
                heads.add(m.plot.head());
            }
        var out = new JsonObject();
        addGrid(
                out,
                occupied,
                parish.grid(level, yard, null),
                otherStones(level, yard, heads),
                !yard.stallSpots.isEmpty(),
                parish.settings(yard));
        return out;
    }

    private static void addGrid(
            JsonObject out,
            JsonArray occupied,
            GravePlan.Grid grid,
            List<Plot> old,
            boolean marked,
            GraveSettings settings) {
        for (var stone : old.stream().limit(64).toList()) {
            var row = Parish.point(stone);
            row.addProperty("legacy", true);
            occupied.add(row);
        }
        var vacant = new JsonArray();
        for (var plot : grid.free()) vacant.add(Parish.point(plot));
        var blocked = new JsonArray();
        for (var problem : grid.blocked()) {
            var row = Parish.point(problem.plot());
            row.addProperty("reason", problem.reason());
            blocked.add(row);
        }
        out.addProperty("marked", marked);
        out.addProperty("aisle", marked ? 1 : settings.aisle());
        out.add("graves", occupied);
        out.add("vacant", vacant);
        out.add("obstacles", blocked);
    }
}
