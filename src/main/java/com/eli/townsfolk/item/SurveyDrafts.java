package com.eli.townsfolk.item;

import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * Persistent server-owned selection. The tool and ledger both operate on this same player state.
 */
final class SurveyDrafts {
    private static final String ACTIVE = "TownsfolkSurveyEditor";
    private static final String BASE = "TownsfolkSurveyBase";
    private static final String PARKED = "TownsfolkSurveyDrafts";
    private static final String UNDO = "TownsfolkSurveyUndo";
    private static final String REDO = "TownsfolkSurveyRedo";
    private static final int HISTORY_LIMIT = 12;
    private static final int PARKED_HISTORIES = 4;

    private SurveyDrafts() {}

    static String dimension(ServerPlayer player) {
        return player.serverLevel().dimension().location().toString();
    }

    static CompoundTag current(ServerPlayer player) {
        CompoundTag draft = player.getPersistentData().getCompound(ACTIVE);
        if (!dimension(player).equals(draft.getString("dimension"))) return new CompoundTag();
        // Keep unfinished selections from the first menu-based editor.
        if (!draft.contains("mode")) {
            draft.putString(
                    "mode",
                    draft.contains("corner")
                            ? "corners"
                            : draft.getBoolean("entranceMode") ? "entrances" : "view");
            draft.remove("entranceMode");
            draft.putBoolean("dirty", true);
            player.getPersistentData().remove(UNDO);
        }
        return draft;
    }

    private static String key(String dimension, UUID village, @Nullable Long edit) {
        return dimension + "/" + village + "/" + (edit == null ? "new" : edit);
    }

    static @Nullable Long edit(CompoundTag draft) {
        return draft.contains("edit") ? draft.getLong("edit") : null;
    }

    static boolean parked(ServerPlayer player, Village village, @Nullable Long edit) {
        if (!player.getPersistentData().contains(PARKED)) return false;
        var stored =
                player.getPersistentData()
                        .getCompound(PARKED)
                        .get(key(dimension(player), village.id, edit));
        return stored instanceof CompoundTag data && dirty(data, data.getCompound(ACTIVE));
    }

    private static CompoundTag capture(Building building) {
        var base = new CompoundTag();
        base.putString("type", building.type.key());
        if (!building.stallSpots.isEmpty())
            base.putLongArray(
                    "stallSpots",
                    building.stallSpots.stream()
                            .mapToLong(net.minecraft.core.BlockPos::asLong)
                            .toArray());
        if (!building.waypoints.isEmpty())
            base.putLongArray(
                    "routeHints",
                    building.waypoints.stream()
                            .mapToLong(net.minecraft.core.BlockPos::asLong)
                            .toArray());
        base.putString("name", building.customName());
        base.put("areas", BuildingZones.saveAreas(building.areas()));
        base.put("entrances", BuildingZones.saveEntrances(building.entrances()));
        base.put("areaNames", labels(building.surveyLabels(false)));
        base.put("doorNames", labels(building.surveyLabels(true)));
        names(base, false);
        names(base, true);
        return base;
    }

    static boolean dirty(CompoundTag data, CompoundTag draft) {
        if (draft.contains("corner")) return true;
        if (!draft.getBoolean("dirty")) return false;
        if (!draft.contains("edit"))
            return !draft.getString("name").isEmpty()
                    || draft.contains("type")
                    || !draft.getList("areas", Tag.TAG_INT_ARRAY).isEmpty()
                    || !draft.getList("entrances", Tag.TAG_COMPOUND).isEmpty();
        if (!data.contains(BASE)) return true;
        var base = data.getCompound(BASE);
        if (!java.util.Arrays.equals(
                base.getLongArray("stallSpots"), draft.getLongArray("stallSpots"))) return true;
        if (!java.util.Arrays.equals(
                base.getLongArray("routeHints"), draft.getLongArray("routeHints"))) return true;
        for (String field : base.getAllKeys())
            if (!base.get(field).equals(draft.get(field))) return true;
        return false;
    }

    /** Compare only the saved survey, not changing runtime contents such as beds or workers. */
    static String conflict(ServerPlayer player, Village village, CompoundTag draft) {
        if (!draft.contains("edit")) return "";
        var building = village.buildings.get(draft.getLong("edit"));
        if (building == null) return "townsfolk.survey.gone";
        var data = player.getPersistentData();
        var current = capture(building);
        if (!data.contains(BASE)) data.put(BASE, current);
        return data.getCompound(BASE).equals(current) ? "" : "village.survey.changed";
    }

    /**
     * Retain every unfinished drawing. Only the four most recently parked undo logs stay in player
     * NBT.
     */
    private static void trimHistory(CompoundTag drafts, String dimension, Village village) {
        for (String key : List.copyOf(drafts.getAllKeys())) {
            var old = drafts.getCompound(key).getCompound(ACTIVE);
            if (dimension.equals(old.getString("dimension"))
                    && old.hasUUID("village")
                    && village.id.equals(old.getUUID("village"))
                    && old.contains("edit")
                    && !village.buildings.containsKey(old.getLong("edit"))) drafts.remove(key);
        }
        drafts.getAllKeys().stream()
                .map(drafts::getCompound)
                .filter(d -> d.contains(UNDO) || d.contains(REDO))
                .sorted(Comparator.comparingLong((CompoundTag d) -> d.getLong("used")).reversed())
                .skip(PARKED_HISTORIES)
                .forEach(
                        d -> {
                            d.remove(UNDO);
                            d.remove(REDO);
                        });
    }

    static CompoundTag select(ServerPlayer player, Village village, @Nullable Building building) {
        CompoundTag data = player.getPersistentData();
        CompoundTag drafts = data.getCompound(PARKED);
        CompoundTag old = data.getCompound(ACTIVE);
        String requested =
                key(
                        dimension(player),
                        village.id,
                        building == null ? null : building.framePos.asLong());
        if (old.hasUUID("village")) {
            String previous = key(old.getString("dimension"), old.getUUID("village"), edit(old));
            if (previous.equals(requested)) {
                if (dirty(data, old) || conflict(player, village, old).isEmpty())
                    return current(player);
            } else if (dirty(data, old) || !old.contains("mode") || canRedo(player)) {
                CompoundTag parked = new CompoundTag();
                parked.put(ACTIVE, old);
                if (data.contains(BASE)) parked.put(BASE, data.getCompound(BASE));
                parked.put(UNDO, data.getList(UNDO, Tag.TAG_COMPOUND));
                parked.put(REDO, data.getList(REDO, Tag.TAG_COMPOUND));
                parked.putLong("used", player.serverLevel().getGameTime());
                drafts.put(previous, parked);
            }
        }
        clear(player);
        if (drafts.contains(requested)) {
            CompoundTag parked = drafts.getCompound(requested);
            data.put(ACTIVE, parked.getCompound(ACTIVE));
            if (parked.contains(BASE)) data.put(BASE, parked.getCompound(BASE));
            data.put(UNDO, parked.getList(UNDO, Tag.TAG_COMPOUND));
            data.put(REDO, parked.getList(REDO, Tag.TAG_COMPOUND));
            drafts.remove(requested);
        } else {
            var draft = new CompoundTag();
            draft.putString("dimension", dimension(player));
            draft.putUUID("village", village.id);
            draft.putString("mode", "view");
            if (building != null) {
                draft.putLong("edit", building.framePos.asLong());
                var base = capture(building);
                data.put(BASE, base);
                draft.merge(base);
            }
            data.put(ACTIVE, draft);
        }
        trimHistory(drafts, dimension(player), village);
        if (drafts.isEmpty()) data.remove(PARKED);
        else data.put(PARKED, drafts);
        return current(player);
    }

    static void clear(ServerPlayer player) {
        player.getPersistentData().remove(ACTIVE);
        player.getPersistentData().remove(BASE);
        player.getPersistentData().remove(UNDO);
        player.getPersistentData().remove(REDO);
    }

    private static ListTag labels(List<String> labels) {
        ListTag result = new ListTag();
        for (String label : labels) result.add(StringTag.valueOf(label));
        return result;
    }

    /**
     * Keep labels aligned with geometry, including buildings saved before labels were introduced.
     */
    static ListTag names(CompoundTag draft, boolean doors) {
        String key = doors ? "doorNames" : "areaNames";
        int size =
                doors
                        ? draft.getList("entrances", Tag.TAG_COMPOUND).size()
                        : draft.getList("areas", Tag.TAG_INT_ARRAY).size();
        ListTag names = draft.getList(key, Tag.TAG_STRING);
        while (names.size() < size) names.add(StringTag.valueOf(""));
        while (names.size() > size) names.removeLast();
        draft.put(key, names);
        return names;
    }

    static boolean canUndo(ServerPlayer player) {
        return !player.getPersistentData().getList(UNDO, Tag.TAG_COMPOUND).isEmpty();
    }

    static boolean canRedo(ServerPlayer player) {
        return !player.getPersistentData().getList(REDO, Tag.TAG_COMPOUND).isEmpty();
    }

    static void checkpoint(ServerPlayer player, CompoundTag draft) {
        push(player, draft, UNDO);
        player.getPersistentData().remove(REDO);
        draft.putBoolean("dirty", true);
    }

    private static void push(ServerPlayer player, CompoundTag draft, String stack) {
        ListTag history = player.getPersistentData().getList(stack, Tag.TAG_COMPOUND);
        if (history.size() >= HISTORY_LIMIT) history.removeFirst();
        CompoundTag snapshot = draft.copy();
        // A two-click area is a single undo step. Never replay a partial operation or stale world
        // scan.
        finish(snapshot);
        snapshot.remove("feedback");
        snapshot.remove("problem");
        history.add(snapshot);
        player.getPersistentData().put(stack, history);
    }

    static CompoundTag restore(ServerPlayer player, CompoundTag draft, boolean redo) {
        ListTag history = player.getPersistentData().getList(redo ? REDO : UNDO, Tag.TAG_COMPOUND);
        if (history.isEmpty()) return draft;
        push(player, draft, redo ? UNDO : REDO);
        CompoundTag previous = (CompoundTag) history.removeLast();
        player.getPersistentData().put(ACTIVE, previous);
        return previous;
    }

    static void finish(CompoundTag draft) {
        draft.remove("routeFrom");
        draft.remove("corner");
        draft.putString("mode", "view");
    }
}
