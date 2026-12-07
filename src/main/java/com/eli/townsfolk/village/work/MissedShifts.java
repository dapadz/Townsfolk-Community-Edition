package com.eli.townsfolk.village.work;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkTags;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.server.TickMonitor;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.farming.FarmCatchUp;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.ShiftRecipes;
import com.eli.townsfolk.village.production.ShiftStock;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * Account for work while either side is absent. Commit against real inventories only after both
 * return.
 */
@EventBusSubscriber(modid = Townsfolk.MODID)
public final class MissedShifts {
    private static final int DAY = 24_000, MAX_BATCHES = Calendar.WEEK * 2;

    private record Entry(long site, Profession role, long left, long day, int time, int credit) {
        Entry ready(int amount) {
            return new Entry(site, role, -1, day, time, amount);
        }
    }

    private final Map<UUID, Entry> ledger = new HashMap<>();
    private final LinkedHashSet<UUID> queue = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> waiting = new LinkedHashSet<>();

    public void remove(UUID id) {
        ledger.remove(id);
        queue.remove(id);
        waiting.remove(id);
    }

    private static boolean eligible(TownsfolkEntity worker) {
        return !worker.isChild()
                && !Hospital.onLeave(worker)
                && !worker.isJailed()
                && !worker.isUnderArrest()
                && !worker.isNoAi()
                && worker.getHunger() >= 12;
    }

    @SubscribeEvent
    public static void onUnload(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof TownsfolkEntity worker)) return;
        // Moving a section to HIDDEN ends tracking before Minecraft marks its entities
        // UNLOADED_TO_CHUNK. No second leave event is fired when the save finishes.
        var reason = worker.getRemovalReason();
        if (reason != null && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK) return;
        if (reason == null) worker.trackingEnded();
        if (!worker.isResident()) return;
        var town = VillageSavedData.get(level).villages.get(worker.getVillageId());
        if (town == null) return;
        if (town.roster.containsKey(worker.getUUID())) town.noteResident(worker);
        var shifts = town.shifts;
        UUID id = worker.getUUID();
        var previous = shifts.ledger.get(id);
        shifts.remove(id);
        var post = town.farms.get(id);
        Profession role = worker.getProfession();
        if (town.hiring.awaitingJoin(id)) {
            if (previous != null) shifts.ledger.put(id, previous);
            return;
        }
        if (post == null
                || !eligible(worker)
                || !town.roster.containsKey(id)
                || !supports(role)
                || town.sickLeave.isCover(id)) return;
        Building site = town.buildings.get(post.building());
        if (site == null || !role.worksAt(site.type)) return;
        if (previous != null) shifts.ledger.put(id, previous);
        shifts.begin(level, id, site, role);
    }

    private static boolean supports(Profession role) {
        return ShiftRecipes.supports(role) || FarmCatchUp.supports(role);
    }

    void begin(ServerLevel level, UUID id, Building site, Profession role) {
        if (!supports(role)) return;
        long key = site.framePos.asLong();
        Entry previous = ledger.get(id);
        boolean same = previous != null && previous.role == role && previous.site == key;
        if (same && previous.left >= 0) return;
        remove(id);
        ledger.put(
                id,
                new Entry(
                        key,
                        role,
                        VillageClock.get(level).activeTicks(),
                        Calendar.day(level),
                        Math.floorMod(level.getDayTime(), DAY),
                        same ? previous.credit : 0));
        VillageSavedData.get(level).setDirty();
    }

    public void monitor(
            ServerLevel level,
            Village town,
            ResidentRecord person,
            Profession role,
            Building site,
            TownsfolkEntity worker,
            boolean loaded) {
        if (!supports(role)
                || person.unavailable
                || town.onExpedition(person.id)
                || worker != null && !eligible(worker)) {
            if (ledger.containsKey(person.id)) remove(person.id);
            return;
        }
        if (worker == null || !loaded) {
            begin(level, person.id, site, role);
        } else {
            Entry entry = ledger.get(person.id);
            if (entry != null
                    && (entry.left >= 0
                            || !queue.contains(person.id) && !waiting.contains(person.id)))
                joined(level, town, worker);
        }
    }

    /**
     * 2 production opportunities per full working day. Breaks and rostered days off do not count.
     * Only ticks with the daylight cycle running count towards a shift.
     */
    static int opportunities(
            long elapsed, long day, int time, int start, int end, LongPredicate off) {
        if (elapsed <= 0 || start < 0 || start >= end || end > DAY || time < 0 || time >= DAY)
            return 0;
        int lunch = Schedule.breakStart(start, end), resume = Schedule.breakEnd(start, end);
        int daily = lunch - start + end - resume;
        if (daily <= 0 || resume < lunch) return 0;
        int left = (int) Math.min(elapsed, (long) Calendar.WEEK * DAY), work = 0;
        while (left > 0) {
            int until = Math.min(DAY, time + left);
            if (!off.test(day)) {
                work += Math.max(0, Math.min(until, lunch) - Math.max(time, start));
                work += Math.max(0, Math.min(until, end) - Math.max(time, resume));
            }
            left -= until - time;
            time = 0;
            day++;
        }
        return Math.min(MAX_BATCHES, 2 * work / daily);
    }

    /**
     * Wait for the worker's first server tick. The join event precedes registration and can fire
     * for a hidden section or an entity with a duplicate UUID.
     */
    public void joined(ServerLevel level, Village town, TownsfolkEntity worker) {
        var entry = ledger.get(worker.getUUID());
        if (entry == null) return;
        Building site = town.buildings.get(entry.site);
        if (site != null && !BuildingScanner.contentsLoaded(level, site)) return;
        joinedAt(level, town, worker, VillageClock.get(level).activeTicks());
    }

    public void joinedAt(ServerLevel level, Village town, TownsfolkEntity worker, long now) {
        UUID id = worker.getUUID();
        var entry = ledger.get(id);
        if (entry == null) return;
        if (entry.role != worker.getProfession() || !eligible(worker)) {
            remove(id);
            return;
        }
        if (entry.left >= 0) {
            town.week.refresh(Calendar.day(level), level.getGameTime());
            int earned =
                    opportunities(
                            now - entry.left,
                            entry.day,
                            entry.time,
                            town.workStart,
                            town.workEnd,
                            day -> town.week.off(id, day));
            entry = entry.ready(Math.min(MAX_BATCHES, entry.credit + earned));
        }
        if (entry.credit == 0) {
            remove(id);
            return;
        }
        ledger.put(id, entry);
        waiting.remove(id);
        queue.add(id);
    }

    static boolean usableStorage(ServerLevel level, Building site, BlockPos pos) {
        if (!site.ownsPointsAt(pos) || !LoadedChunks.contains(level, pos)) return false;
        var state = level.getBlockState(pos);
        if (!state.is(TownsfolkTags.VILLAGE_STORAGE)
                || !(level.getBlockEntity(pos) instanceof Container)) return false;
        if (state.getBlock() instanceof ChestBlock
                && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            var other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (!site.ownsPointsAt(other)
                    || !LoadedChunks.contains(level, other)
                    || !level.getBlockState(other).is(state.getBlock())) return false;
        }
        return true;
    }

    /** Process at most one worker and one batch per village every four ticks. */
    public void tick(ServerLevel level, Village town, long localTick) {
        if (!waiting.isEmpty() && localTick % 40 == 0) {
            queue.addAll(waiting);
            waiting.clear();
        }
        if (queue.isEmpty()) return;
        long start = System.nanoTime();
        UUID id = queue.removeFirst();
        Entry entry = ledger.get(id);
        if (entry == null) return;
        try {
            var post = town.farms.get(id);
            Building site = town.buildings.get(entry.site);
            if (post == null
                    || post.building() != entry.site
                    || site == null
                    || !entry.role.worksAt(site.type)
                    || !town.roster.containsKey(id)) {
                remove(id);
                return;
            }
            if (!(level.getEntity(id) instanceof TownsfolkEntity worker)) return;
            if (worker.getProfession() != entry.role
                    || !worker.isAlive()
                    || !town.id.equals(worker.getVillageId())
                    || !eligible(worker)) {
                remove(id);
                return;
            }
            if (site.shopBusy || !BuildingScanner.contentsLoaded(level, site)) {
                waiting.add(id);
                return;
            }
            // Consume the opportunity before committing. A lack of supplies never creates a
            // deferred purchase.
            remove(id);
            if (entry.role != Profession.FARMER && !ProfessionBuildings.equipped(level, site))
                return;
            var stores = new ArrayList<Container>();
            for (var p : StorageAccess.positions(level, site.containers)) {
                if (!usableStorage(level, site, p)) continue;
                Container store = StorageAccess.container(level, p);
                if (store != null && !stores.contains(store)) stores.add(store);
            }
            if (stores.isEmpty() && entry.role != Profession.FARMER) return;
            if (FarmCatchUp.supports(entry.role)) {
                if (FarmCatchUp.perform(level, town, worker, site, stores))
                    completed(town, id, entry);
                return;
            }
            var stock =
                    new ShiftStock(
                            List.of(worker.services.supplies, worker.inventory),
                            stores,
                            WorkSupplies.publicStock(worker));
            if (entry.role == Profession.HERBALIST && !stock.has(s -> s.is(Items.SHEARS))) return;
            for (var order : ShiftRecipes.orders(level, town, site, entry.role)) {
                if (!stock.tryMake(order)) continue;
                completed(town, id, entry);
                return;
            }
        } finally {
            TickMonitor.add(level, "production", start);
        }
    }

    private void completed(Village town, UUID id, Entry entry) {
        town.contentsChanged();
        if (entry.credit > 1) {
            ledger.put(id, entry.ready(entry.credit - 1));
            queue.add(id);
        }
    }

    public ListTag save() {
        var list = new ListTag();
        ledger.forEach(
                (id, entry) -> {
                    var t = new CompoundTag();
                    t.putUUID("worker", id);
                    t.putLong("site", entry.site);
                    t.putString("role", entry.role.key());
                    t.putLong("left", entry.left);
                    t.putLong("day", entry.day);
                    t.putInt("time", entry.time);
                    t.putInt("credit", entry.credit);
                    list.add(t);
                });
        return list;
    }

    public void load(ListTag list) {
        ledger.clear();
        queue.clear();
        waiting.clear();
        for (int i = 0; i < list.size(); i++) {
            var t = list.getCompound(i);
            if (!t.hasUUID("worker") || !t.contains("site") || !t.contains("left")) continue;
            var entry =
                    new Entry(
                            t.getLong("site"),
                            Profession.byKey(t.getString("role")),
                            t.getLong("left"),
                            t.getLong("day"),
                            t.getInt("time"),
                            Math.clamp(t.getInt("credit"), 0, MAX_BATCHES));
            ledger.put(t.getUUID("worker"), entry);
        }
    }
}
