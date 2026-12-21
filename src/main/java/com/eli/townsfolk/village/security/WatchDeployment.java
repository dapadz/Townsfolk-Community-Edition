package com.eli.townsfolk.village.security;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.work.ResidentRoutine.GuardShift;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/** Daily allocation of the available watch. Never writes to personal or named orders. */
public record WatchDeployment(GuardShift shift, Duty duty, @Nullable BlockPos center) {
    public enum Duty {
        MANUAL,
        POST,
        AREA,
        AUTO
    }

    /** Preview and AI use the same assignments. Only the guard goal performs street searches. */
    static Map<UUID, WatchDeployment> plan(ServerLevel level, Village town, long day) {
        town.week.refresh(day, level.getGameTime());
        var available = town.week.availableGuards(day);
        var plan = new LinkedHashMap<UUID, WatchDeployment>();
        if (available.isEmpty()) return plan;
        var posts = new ArrayList<BlockPos>();
        var venues = new ArrayList<BlockPos>();
        var districts = new ArrayList<BlockPos>();
        for (var site : town.buildings.values()) {
            boolean post = site.type == BuildingType.GUARD_POST;
            var point = post ? site.doorPos : site.outsidePos();
            if (!town.isInside(point) || !LoadedChunks.contains(level, point)) continue;
            if (post) posts.add(point);
            else if (site.type.isVenue() || site.type == BuildingType.TOWN_SQUARE)
                venues.add(point);
            else districts.add(point);
        }
        // Keep assignments stable when saving, loading or changing the order of the town book.
        posts.sort(BlockPos::compareTo);
        venues.sort(BlockPos::compareTo);
        districts.sort(BlockPos::compareTo);
        for (GuardShift shift : GuardShift.values()) {
            var free = new ArrayList<UUID>();
            var taken = new HashSet<Long>();
            for (UUID id : available) {
                if (town.week.watch(id, day) != shift) continue;
                WatchOrders order = town.watch.orders(id);
                if (order.applies(shift)
                        && (order.district() != null || !order.points().isEmpty())) {
                    if (order.district() != null) taken.add(VillageWatch.cell(order.district()));
                    for (var point : order.points()) taken.add(VillageWatch.cell(point));
                    plan.put(id, new WatchDeployment(shift, Duty.MANUAL, order.district()));
                } else free.add(id);
            }
            int next = 0;
            // Relief overlaps both regular watches and reinforces busy streets instead of posts.
            if (shift != GuardShift.RELIEF) {
                for (BlockPos post : posts) {
                    if (next >= free.size()) break;
                    plan.put(free.get(next++), new WatchDeployment(shift, Duty.POST, post));
                    taken.add(VillageWatch.cell(post));
                }
            }
            for (var sites : List.of(venues, districts)) {
                for (BlockPos point : sites) {
                    if (next >= free.size()) break;
                    if (taken.add(VillageWatch.cell(point)))
                        plan.put(free.get(next++), new WatchDeployment(shift, Duty.AREA, point));
                }
            }
            while (next < free.size())
                plan.put(free.get(next++), new WatchDeployment(shift, Duty.AUTO, null));
        }
        return plan;
    }

    JsonObject describe(UUID guard) {
        var row = new JsonObject();
        row.addProperty("id", guard.toString());
        row.addProperty("shift", shift.name().toLowerCase(Locale.ROOT));
        row.addProperty("duty", duty.name().toLowerCase(Locale.ROOT));
        if (center != null) row.addProperty("at", center.toShortString());
        return row;
    }
}
