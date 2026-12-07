package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.block.GraveBedBlock;
import com.eli.townsfolk.block.GravestoneBlock;
import com.eli.townsfolk.block.GravestoneEntity;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.network.book.VillageViewPayload;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.ResidentRecord;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import org.jspecify.annotations.Nullable;

/**
 * Persistent addresses and events shared by the church, graveyards, ledger and visiting families.
 */
public final class Parish {
    final Village village;
    final Map<UUID, Memorial> entries = new LinkedHashMap<>();
    private final Map<Long, GraveSettings> plans = new HashMap<>();
    private final GraveRenovation renovation = new GraveRenovation(this);
    private final Map<Long, Long> surveys = new HashMap<>();
    private static final String LAST_VISIT = "townsfolk:last_memorial_visit";
    private List<Memorial> commemorations = List.of();
    private long commemorationsDay = Long.MIN_VALUE;
    private long rang = -1, reviewed = -1;
    public final ParishMeals meals;

    public Parish(Village village) {
        this.village = village;
        meals = new ParishMeals(village);
    }

    private static void dirty(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        var graves = new ListTag();
        entries.values().forEach(m -> graves.add(m.save()));
        tag.put("Memorials", graves);
        var settings = new ListTag();
        plans.forEach(
                (key, plan) -> {
                    var row = new CompoundTag();
                    row.putLong("Building", key);
                    plan.save(row);
                    settings.add(row);
                });
        tag.put("Plans", settings);
        tag.putLong("Rang", rang);
        tag.put("Meals", meals.save());
        return tag;
    }

    public void load(CompoundTag tag) {
        entries.clear();
        plans.clear();
        renovation.clear();
        surveys.clear();
        commemorationsDay = Long.MIN_VALUE;
        rang = tag.contains("Rang") ? tag.getLong("Rang") : -1;
        for (var value : tag.getList("Memorials", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) value;
            if (row.hasUUID("Person")) entries.put(row.getUUID("Person"), Memorial.load(row));
        }
        for (var value : tag.getList("Plans", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) value;
            plans.put(row.getLong("Building"), GraveSettings.load(row));
        }
        meals.load(tag.getList("Meals", Tag.TAG_COMPOUND));
    }

    /**
     * Old stones are matched only on a unique name AND day. Empty player markers remain untouched.
     */
    void survey(ServerLevel level, Building yard, boolean force) {
        if (yard.type != BuildingType.GRAVEYARD || !BuildingScanner.contentsLoaded(level, yard))
            return;
        long key = yard.framePos.asLong(), now = level.getGameTime();
        if (!force && now - surveys.getOrDefault(key, Long.MIN_VALUE / 2) < 1200) return;
        surveys.put(key, now);
        for (var area : yard.areas()) {
            for (int x = area.minX() >> 4; x <= area.maxX() >> 4; x++)
                for (int z = area.minZ() >> 4; z <= area.maxZ() >> 4; z++) {
                    var chunk = level.getChunkSource().getChunkNow(x, z);
                    if (chunk == null) continue;
                    for (var tile : List.copyOf(chunk.getBlockEntities().values())) {
                        if (tile instanceof GravestoneEntity stone
                                && GravePlan.inside(yard, stone.getBlockPos()))
                            adopt(level, yard, stone);
                    }
                }
        }
        for (var m : entries.values())
            if (yard.framePos.equals(m.yard)
                    && m.buried
                    && m.plot != null
                    && LoadedChunks.contains(level, m.plot.head())) {
                if (!matches(level, m)) {
                    m.plot = null;
                    m.buried = false;
                    dirty(level);
                } else if (!m.legacy) updateBed(level, m, Calendar.day(level));
            }
    }

    private void adopt(ServerLevel level, Building b, GravestoneEntity stone) {
        if (stone.who().isBlank() || stone.village() != null && !village.id.equals(stone.village()))
            return;
        UUID id =
                stone.person() != null
                        ? stone.person()
                        : village.historyFamily.uniqueMemorial(stone.who(), stone.day());
        if (id == null || !village.historyFamily.departed(id)) return;
        Memorial m = entries.computeIfAbsent(id, Memorial::new);
        if (m.plot != null) return;
        var person = village.historyFamily.person(id);
        stone.link(village.id, id, person.profession);
        m.epitaph = stone.epitaph();
        m.age = stone.ageDays();
        m.cared = stone.day();
        m.plot =
                new GravePlan.Plot(
                        stone.getBlockPos(),
                        stone.getBlockState().getValue(GravestoneBlock.FACING));
        m.yard = b.framePos;
        m.buried = true;
        m.legacy =
                !LoadedChunks.contains(level, m.plot.foot())
                        || !level.getBlockState(m.plot.foot()).is(ModBlocks.GRAVE_BED.get());
        m.pending = false;
        commemorationsDay = Long.MIN_VALUE;
        dirty(level);
    }

    boolean matches(ServerLevel level, Memorial m) {
        return m.plot != null
                && LoadedChunks.contains(level, m.plot.head())
                && level.getBlockEntity(m.plot.head()) instanceof GravestoneEntity stone
                && m.person.equals(stone.person())
                && village.id.equals(stone.village());
    }

    GravePlan.Grid grid(ServerLevel level, Building b, @Nullable Memorial except) {
        var known =
                entries.values().stream()
                        .filter(m -> m != except && m.plot != null && b.framePos.equals(m.yard))
                        .toList();
        // A legacy stone counts against capacity, but has no second block and must not anchor new
        // rows.
        var occupied = known.stream().filter(m -> !m.legacy).map(m -> m.plot).toList();
        var layout = settings(b);
        var grid = GravePlan.grid(level, b, occupied, layout, Set.of());
        return b.stallSpots.isEmpty()
                ? new GravePlan.Grid(
                        grid.free().stream()
                                .limit(Math.max(0, layout.target() - known.size()))
                                .toList(),
                        grid.blocked())
                : grid;
    }

    boolean spouses(UUID a, UUID b) {
        ResidentRecord first = village.historyFamily.person(a),
                second = village.historyFamily.person(b);
        return first != null
                && second != null
                && (a.equals(second.spouse) || b.equals(first.spouse));
    }

    boolean family(UUID a, UUID b) {
        ResidentRecord first = village.historyFamily.person(a),
                second = village.historyFamily.person(b);
        return first != null
                && second != null
                && (a.equals(second.spouse)
                        || b.equals(first.spouse)
                        || a.equals(second.mother)
                        || a.equals(second.father)
                        || b.equals(first.mother)
                        || b.equals(first.father)
                        || first.mother != null && first.mother.equals(second.mother)
                        || first.father != null && first.father.equals(second.father));
    }

    private GravePlan.@Nullable Plot choose(ServerLevel level, Building b, Memorial m) {
        var available = grid(level, b, m).free();
        if (available.isEmpty()) return null;
        if (settings(b).family()) {
            var kin =
                    entries.values().stream()
                            .filter(
                                    relative ->
                                            relative != m
                                                    && relative.plot != null
                                                    && b.framePos.equals(relative.yard)
                                                    && family(m.person, relative.person))
                            .min(
                                    Comparator.comparing(
                                            relative -> !spouses(m.person, relative.person)))
                            .orElse(null);
            if (kin != null) return nearest(available, kin.plot);
        }
        return available.getFirst();
    }

    static GravePlan.Plot nearest(List<GravePlan.Plot> available, GravePlan.Plot relative) {
        return available.stream()
                .min(
                        Comparator.comparingDouble(
                                p ->
                                        p.head().distSqr(relative.head())
                                                + (p.facing() == relative.facing() ? 0 : 24)))
                .orElseThrow();
    }

    private boolean allocate(ServerLevel level, Memorial m) {
        var yards = new ArrayList<>(village.buildingsOf(BuildingType.GRAVEYARD));
        for (var b : yards) survey(level, b, false);
        yards.sort(Comparator.comparingDouble(b -> b.center().distSqr(village.center())));
        for (var relative : entries.values()) {
            if (relative != m && relative.plot != null && family(m.person, relative.person)) {
                Building preferred = village.buildings.get(relative.yard.asLong());
                if (preferred == null || !settings(preferred).family()) continue;
                if (yards.remove(preferred)) yards.addFirst(preferred);
                break;
            }
        }
        for (var b : yards) {
            var plot = choose(level, b, m);
            if (plot != null) {
                m.plot = plot;
                m.yard = b.framePos;
                return true;
            }
        }
        return false;
    }

    boolean reserve(
            ServerLevel level,
            TownsfolkEntity person,
            Component cause,
            Set<UUID> friends,
            long service) {
        if (entries.containsKey(person.getUUID()))
            return entries.get(person.getUUID()).plot != null;
        var m = new Memorial(person.getUUID());
        m.age = person.getAgeDays();
        m.epitaph = cause;
        person.getMemories().forEach(story -> m.memories.add(story.copy()));
        m.mourners.addAll(friends);
        m.service = service;
        m.pending = true;
        entries.put(m.person, m);
        dirty(level);
        return allocate(level, m);
    }

    /**
     * Place both blocks first. Never remove the old stone before validating and inscribing the new
     * one.
     */
    private boolean place(ServerLevel level, Memorial m, Building yard, GravePlan.Plot plot) {
        var person = village.historyFamily.person(m.person);
        if (person == null
                || !village.historyFamily.departed(m.person)
                || yard.type != BuildingType.GRAVEYARD
                || !GravePlan.valid(level, yard, plot)
                || m.buried && !matches(level, m)) return false;
        int style =
                m.buried
                        ? level.getBlockState(m.plot.head()).getValue(GravestoneBlock.STYLE)
                        : GraveModels.burial(level, this, yard, m, plot);
        int care = 1;
        if (m.buried) {
            if (!LoadedChunks.contains(level, m.plot.foot())
                    || level.getBlockState(m.plot.head()).getValue(GravestoneBlock.FACING)
                            != m.plot.facing()) return false;
            var old = level.getBlockState(m.plot.foot());
            if (old.is(ModBlocks.GRAVE_BED.get())) {
                if (m.legacy || old.getValue(GraveBedBlock.FACING) != m.plot.facing()) return false;
                care = old.getValue(GraveBedBlock.CARE);
            } else if (!m.legacy) {
                // A missing bed blocks a batch, but the owner can still move this one marker
                // explicitly.
                care = careState(m, Calendar.day(level));
            }
        }
        var head =
                ModBlocks.GRAVESTONE
                        .get()
                        .defaultBlockState()
                        .setValue(GravestoneBlock.FACING, plot.facing())
                        .setValue(GravestoneBlock.STYLE, style);
        var bed =
                ModBlocks.GRAVE_BED
                        .get()
                        .defaultBlockState()
                        .setValue(GraveBedBlock.FACING, plot.facing())
                        .setValue(GraveBedBlock.CARE, care);
        if (!level.setBlock(plot.head(), head, 3)) return false;
        if (!(level.getBlockEntity(plot.head()) instanceof GravestoneEntity stone)
                || !level.setBlock(plot.foot(), bed, 3)) {
            if (level.getBlockState(plot.head()).is(ModBlocks.GRAVESTONE.get()))
                level.removeBlock(plot.head(), false);
            return false;
        }
        stone.inscribe(person.name, m.epitaph, village.historyFamily.deathDay(m.person), m.age);
        stone.link(village.id, m.person, person.profession);
        if (m.buried && (!matches(level, m) || !level.removeBlock(m.plot.head(), false))) {
            level.removeBlock(plot.head(), false);
            return false;
        }
        m.plot = plot;
        m.yard = yard.framePos;
        if (!m.buried) m.cared = Calendar.day(level);
        m.buried = true;
        m.legacy = false;
        m.pending = false;
        commemorationsDay = Long.MIN_VALUE;
        level.playSound(null, plot.head(), SoundEvents.STONE_PLACE, SoundSource.BLOCKS, .7F, .8F);
        dirty(level);
        return true;
    }

    public @Nullable BlockPos graveOf(UUID person) {
        var m = entries.get(person);
        return m != null && m.plot != null ? m.plot.head() : null;
    }

    public boolean relocate(ServerLevel level, Building target, UUID id) {
        if (target == null
                || target.type != BuildingType.GRAVEYARD
                || !village.historyFamily.departed(id)
                || !BuildingScanner.contentsLoaded(level, target)) return false;
        for (var b : village.buildingsOf(BuildingType.GRAVEYARD)) survey(level, b, true);
        var m = entries.computeIfAbsent(id, Memorial::new);
        if (m.pending || m.buried && !matches(level, m)) return false;
        var selected = choose(level, target, m);
        return selected != null && place(level, m, target, selected);
    }

    public boolean restyle(ServerLevel level, UUID id, long style) {
        var entry = entries.get(id);
        if (style < 0 || style > 5 || entry == null || !entry.buried || !matches(level, entry))
            return false;
        var marker = entry.plot.head();
        var yard = village.buildings.get(entry.yard.asLong());
        if (yard == null || yard.type != BuildingType.GRAVEYARD || !GravePlan.inside(yard, marker))
            return false;
        var state = level.getBlockState(marker);
        if (state.getValue(GravestoneBlock.STYLE) != style
                && !level.setBlockAndUpdate(
                        marker, state.setValue(GravestoneBlock.STYLE, (int) style))) return false;
        entry.personalStyle = true;
        dirty(level);
        return true;
    }

    public boolean unlockStyle(ServerLevel level, UUID id) {
        var entry = entries.get(id);
        if (entry == null || !entry.buried || !entry.personalStyle || !matches(level, entry))
            return false;
        var yard = village.buildings.get(entry.yard.asLong());
        if (yard == null
                || yard.type != BuildingType.GRAVEYARD
                || !GravePlan.inside(yard, entry.plot.head())) return false;
        entry.personalStyle = false;
        dirty(level);
        return true;
    }

    public void tick(ServerLevel level) {
        long today = Calendar.day(level);
        int time = Math.floorMod(level.getDayTime(), 24000);
        for (var yard : village.buildingsOf(BuildingType.GRAVEYARD)) survey(level, yard, false);
        if (entries.isEmpty()) return;
        if (reviewed != today && village.funeralDay < today) Funeral.activate(village, today);
        int[] hours = Events.funeralWindow(village);
        if (village.funeralDay == today && time >= hours[0] && time < hours[1] && rang != today) {
            var bell = village.bellPos(level);
            if (bell == null) bell = village.center();
            if (LoadedChunks.contains(level, bell))
                level.playSound(null, bell, SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 1.8F, .65F);
            rang = today;
            dirty(level);
        }
        // A skipped ceremony, absent priest or unloaded graveyard never loses the biography.
        for (var m : entries.values()) {
            if (!m.pending
                    || m.service > today
                    || m.service == today && time < (hours[0] + hours[1]) / 2) continue;
            var b = m.plot != null ? village.buildings.get(m.yard.asLong()) : null;
            if (b != null && !BuildingScanner.contentsLoaded(level, b)) continue;
            if (b == null
                    || b.type != BuildingType.GRAVEYARD
                    || !GravePlan.valid(level, b, m.plot)) {
                m.plot = null;
                if (!allocate(level, m)) {
                    m.pending = false;
                    dirty(level);
                    continue;
                }
                b = village.buildings.get(m.yard.asLong());
            }
            if (!place(level, m, b, m.plot)) {
                m.plot = null;
                m.pending = false;
                dirty(level);
            }
        }
        if (reviewed != today) {
            reviewed = today;
            for (var m : entries.values()) if (m.buried) updateBed(level, m, today);
        }
    }

    private static int careState(Memorial m, long day) {
        return m.candle == day ? 2 : day - m.cared >= 14 ? 3 : day - m.cared >= 5 ? 0 : 1;
    }

    private void updateBed(ServerLevel level, Memorial m, long day) {
        if (m.legacy || !matches(level, m) || !LoadedChunks.contains(level, m.plot.foot())) return;
        BlockPos pos = m.plot.foot();
        var state = level.getBlockState(pos);
        if (!state.is(ModBlocks.GRAVE_BED.get())
                || state.getValue(GraveBedBlock.FACING) != m.plot.facing()) return;
        int care = careState(m, day);
        if (state.getValue(GraveBedBlock.CARE) != care)
            level.setBlockAndUpdate(pos, state.setValue(GraveBedBlock.CARE, care));
    }

    public @Nullable BlockPos maintenance(ServerLevel level, Building yard) {
        long day = Calendar.day(level);
        return entries.values().stream()
                .filter(
                        m ->
                                m.buried
                                        && m.plot != null
                                        && yard.framePos.equals(m.yard)
                                        && day - m.cared >= 5
                                        && matches(level, m))
                .min(Comparator.comparingLong(m -> m.cared))
                .map(m -> m.plot.head())
                .orElse(null);
    }

    public @Nullable BlockPos address(TownsfolkEntity visitor, boolean funeral) {
        UUID id = visitor.getUUID();
        long today = Calendar.day(visitor.level());
        Memorial choice = null;
        int best = -1;
        for (var m : entries.values()) {
            if (m.plot == null || funeral && m.service != today || !funeral && !m.buried) continue;
            boolean kin = family(id, m.person);
            if (!kin
                    && !m.mourners.contains(id)
                    && !funeral
                    && Calendar.festivalOn(today) != Calendar.Festival.ALL_SOULS) continue;
            int score = kin ? 20 : m.mourners.contains(id) ? 10 : 0;
            long death = village.historyFamily.deathDay(m.person);
            if (!funeral && score > 0 && today > death && (today - death) % Calendar.YEAR == 0)
                score += 25;
            score += Math.floorMod(m.person.hashCode() ^ id.hashCode() ^ (int) today, 7);
            if (score > best) {
                best = score;
                choice = m;
            }
        }
        return choice == null ? null : choice.plot.head();
    }

    public boolean bereaved(UUID guest, long day) {
        return entries.values().stream().anyMatch(m -> m.service == day && family(guest, m.person));
    }

    public boolean leads(TownsfolkEntity guest) {
        if (guest.getProfession() == Profession.PRIEST) return true;
        if (!village.funeralMourners.contains(guest.getUUID())) return false;
        for (var other : village.residents()) {
            if (!other.isAlive()
                    || other.isIll()
                    || other.isSleeping()
                    || other.isJailed()
                    || other.isUnderArrest()
                    || other.getHunger() < 20
                    || ResidentRoutine.essentialDuty(other)) continue;
            if (other.getProfession() == Profession.PRIEST
                    || village.funeralMourners.contains(other.getUUID())
                            && other.getUUID().compareTo(guest.getUUID()) < 0) return false;
        }
        return true;
    }

    /**
     * A private visit on the second day and each anniversary does not occupy the town's shared
     * pastime.
     */
    public @Nullable BlockPos remembrance(TownsfolkEntity visitor) {
        long today = Calendar.day(visitor.level());
        var data = visitor.getPersistentData();
        if (data.contains(LAST_VISIT) && data.getLong(LAST_VISIT) == today) return null;
        if (commemorationsDay != today) {
            commemorationsDay = today;
            commemorations =
                    entries.values().stream()
                            .filter(
                                    m -> {
                                        if (!m.buried || m.plot == null) return false;
                                        long delta =
                                                today - village.historyFamily.deathDay(m.person);
                                        return delta == 2
                                                || delta > 0 && delta % Calendar.YEAR == 0;
                                    })
                            .toList();
        }
        for (var m : commemorations) {
            if (m.plot == null
                    || !m.buried
                    || !LoadedChunks.contains(visitor.level(), m.plot.head())) continue;
            if (family(visitor.getUUID(), m.person) || m.mourners.contains(visitor.getUUID()))
                return m.plot.head();
        }
        return null;
    }

    public BlockPos visitorSpot(ServerLevel level, BlockPos head, TownsfolkEntity visitor) {
        var m =
                entries.values().stream()
                        .filter(e -> e.plot != null && e.plot.head().equals(head))
                        .findFirst()
                        .orElse(null);
        if (m == null) return head;
        var centre = m.plot.visitor();
        var side = m.plot.facing().getClockWise();
        int slot =
                visitor.getProfession() == Profession.PRIEST
                        ? 0
                        : Math.floorMod(visitor.getUUID().hashCode(), 5) - 2;
        for (int i : new int[] {slot, 0, 1, -1, 2, -2}) {
            var pos = centre.relative(side, i);
            if (LoadedChunks.contains(level, pos) && Building.standable(level, pos)) return pos;
        }
        return head;
    }

    public boolean tend(ServerLevel level, BlockPos head, TownsfolkEntity visitor, boolean duty) {
        if (visitor.getVillage() != village
                || !NavigationTargets.atInteraction(visitor, head, null, 5.5)) return false;
        for (var m : entries.values()) {
            if (!m.buried || !m.plot.head().equals(head) || !matches(level, m)) continue;
            long today = Calendar.day(level);
            m.cared = today;
            if (Calendar.festivalOn(today) == Calendar.Festival.ALL_SOULS) m.candle = today;
            updateBed(level, m, today);
            var person = village.historyFamily.person(m.person);
            var data = visitor.getPersistentData();
            if (person != null
                    && !duty
                    && (!data.contains(LAST_VISIT) || data.getLong(LAST_VISIT) != today)
                    && (family(visitor.getUUID(), m.person)
                            || m.mourners.contains(visitor.getUUID()))) {
                data.putLong(LAST_VISIT, today);
                visitor.remember(Text.t("village.parish.recall", person.name));
                visitor.addHappiness(2);
            }
            dirty(level);
            return true;
        }
        return false;
    }

    public void describePerson(JsonObject out, UUID id) {
        var m = entries.get(id);
        out.addProperty("memorial", true);
        if (m == null) return;
        out.addProperty("pendingGrave", m.pending);
        out.addProperty("legacy", m.legacy);
        if (m.plot != null) {
            out.addProperty("grave", m.plot.head().asLong());
            out.addProperty("yard", m.yard.asLong());
        }
        if (!Text.isEmpty(m.epitaph)) out.add("epitaph", Text.json(m.epitaph));
        if (!m.memories.isEmpty()) {
            var memories = new JsonArray();
            m.memories.reversed().forEach(story -> memories.add(Text.json(story)));
            out.add("memories", memories);
        }
        if (m.age >= 0) out.addProperty("age", m.age);
        if (m.cared >= 0) out.addProperty("cared", m.cared);
    }

    public static void openStone(ServerPlayer player, GravestoneEntity stone) {
        var level = player.serverLevel();
        var manager = VillageManager.get(level);
        if (stone.person() == null) {
            for (var town : manager.villages())
                for (var yard : town.buildingsOf(BuildingType.GRAVEYARD)) {
                    if (GravePlan.inside(yard, stone.getBlockPos()))
                        town.parish.adopt(level, yard, stone);
                }
        }
        Village town = stone.village() == null ? null : manager.byId(stone.village());
        if (town != null && town.historyFamily.departed(stone.person())) {
            town.parish.sendCard(player, stone.person(), false);
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("stoneCard", true);
        data.addProperty("name", stone.who());
        data.addProperty("day", stone.day());
        data.addProperty("age", stone.ageDays());
        data.add("epitaph", Text.json(stone.epitaph()));
        VillageViewPayload.send(player, data.toString(), false);
    }

    public void sendCard(ServerPlayer player, UUID person, boolean fromLedger) {
        if (!village.historyFamily.departed(person)) return;
        var data = village.historyFamily.branch(person, -1);
        data.addProperty("stoneCard", true);
        data.addProperty("fromLedger", fromLedger);
        var record = village.historyFamily.person(person);
        data.addProperty("name", record.name);
        data.addProperty("level", record.level);
        data.addProperty("day", village.historyFamily.deathDay(person));
        var entry = entries.get(person);
        boolean governs =
                fromLedger && village.mayGovern(player) && village.isInside(player.blockPosition());
        if (entry != null && entry.buried && matches(player.serverLevel(), entry)) {
            var level = player.serverLevel();
            if (governs) {
                data.addProperty(
                        "style",
                        level.getBlockState(entry.plot.head()).getValue(GravestoneBlock.STYLE));
                data.addProperty("personalStyle", entry.personalStyle);
            }
            if (!entry.legacy && LoadedChunks.contains(level, entry.plot.foot())) {
                var bed = level.getBlockState(entry.plot.foot());
                if (bed.is(ModBlocks.GRAVE_BED.get()))
                    data.addProperty("care", bed.getValue(GraveBedBlock.CARE));
            }
        }
        if (governs) {
            var yards = new JsonArray();
            for (var b : village.buildingsOf(BuildingType.GRAVEYARD)) {
                if (!BuildingScanner.contentsLoaded(player.serverLevel(), b)) continue;
                var row = new JsonObject();
                row.addProperty("yard", b.framePos.asLong());
                row.addProperty(
                        "name",
                        b.customName().isBlank() ? b.center().toShortString() : b.customName());
                yards.add(row);
            }
            data.add("yards", yards);
        }
        VillageViewPayload.send(player, data.toString(), false);
    }

    GraveSettings settings(Building yard) {
        return plans.getOrDefault(yard.framePos.asLong(), GraveSettings.DEFAULT);
    }

    void commit(ServerLevel level, Building yard, GraveSettings settings) {
        plans.put(yard.framePos.asLong(), settings);
        commemorationsDay = Long.MIN_VALUE;
        dirty(level);
    }

    public void edit(ServerPlayer player, Building yard, String action, UUID data) {
        if (yard != null && yard.type == BuildingType.GRAVEYARD)
            renovation.edit(player, yard, action, data);
    }

    public void describe(ServerLevel level, Building b, JsonObject out) {
        if (b.type == BuildingType.CHURCH) {
            meals.describe(level, b, out);
            return;
        }
        if (b.type != BuildingType.GRAVEYARD) return;
        survey(level, b, false);
        var plan = settings(b);
        out.addProperty("axis", b.stallSpots.isEmpty() && plan.axis() > 2 ? 0 : plan.axis());
        out.addProperty("targetGraves", plan.target());
        out.addProperty("graveStyle", plan.style());
        out.addProperty("graveOptions", plan.packet().getMostSignificantBits());
        out.addProperty("markedGraves", b.stallSpots.size());
        var graves = new JsonArray();
        for (var m : entries.values())
            if (m.plot != null && b.framePos.equals(m.yard)) {
                var person = village.historyFamily.person(m.person);
                if (person == null) continue;
                var row = point(m.plot);
                row.addProperty("name", person.name);
                row.addProperty("id", m.person.toString());
                row.addProperty("reserved", !m.buried);
                row.addProperty("legacy", m.legacy);
                graves.add(row);
            }
        var vacant = new JsonArray();
        for (var p : grid(level, b, null).free()) vacant.add(point(p));
        out.add("graves", graves);
        out.add("vacant", vacant);
    }

    static JsonObject point(GravePlan.Plot plot) {
        var out = new JsonObject();
        out.addProperty("pos", plot.head().asLong());
        out.addProperty("facing", plot.facing().get2DDataValue());
        return out;
    }
}
