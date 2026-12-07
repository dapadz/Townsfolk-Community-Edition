package com.eli.townsfolk.item;

import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.network.survey.SurveySnapshot;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingLevels;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;

/** Maintains the current player's building selections between survey tool actions. */
public final class SurveySession {
    private record Inspection(long tick, CompoundTag draft, CompoundTag points) {}

    private static final Map<ServerPlayer, Inspection> INSPECTIONS = new WeakHashMap<>();

    private SurveySession() {}

    public static boolean active(ServerPlayer player) {
        return SurveyDrafts.current(player).hasUUID("village");
    }

    private static boolean authorized(ServerPlayer player, @Nullable Village village) {
        return village != null
                && BuildingZones.editRestriction(village, player, player.blockPosition()) == null;
    }

    private static boolean hasTool(ServerPlayer player) {
        return player.isHolding(ModItems.SURVEY_TOOL.get());
    }

    public static boolean open(ServerPlayer player) {
        if (!hasTool(player) && !player.isHolding(ModItems.VILLAGE_LEDGER.get())) return false;
        var manager = VillageManager.get(player.serverLevel());
        var draft = SurveyDrafts.current(player);
        if (draft.hasUUID("village")) {
            Village current = manager.byId(draft.getUUID("village"));
            if (authorized(player, current)) {
                if (draft.contains("edit")) {
                    Building building = current.buildings.get(draft.getLong("edit"));
                    if (building != null) draft = SurveyDrafts.select(player, current, building);
                }
                publish(player, current, draft, true);
                return true;
            }
        }
        Village nearest =
                manager.villages().stream()
                        .filter(v -> authorized(player, v))
                        .min(
                                Comparator.comparingDouble(
                                        v ->
                                                v.territory.distanceSquared(
                                                        player.blockPosition(), v.townHallFrame)))
                        .orElse(null);
        if (nearest == null) return false;
        publish(player, nearest, SurveyDrafts.select(player, nearest, null), true);
        return true;
    }

    public static void handle(ServerPlayer player, SurveyEdit packet) {
        if (!hasTool(player) && !player.isHolding(ModItems.VILLAGE_LEDGER.get())) return;
        Village village = VillageManager.get(player.serverLevel()).byId(packet.village());
        if (!authorized(player, village)) return;
        String action = packet.action();
        if (action.equals("new") || action.equals("edit")) {
            Building building =
                    action.equals("edit") ? village.buildings.get(packet.building()) : null;
            if (action.equals("edit") && building == null) return;
            publish(player, village, SurveyDrafts.select(player, village, building), true);
            return;
        }

        CompoundTag draft = SurveyDrafts.current(player);
        if (!draft.hasUUID("village")
                || !draft.getUUID("village").equals(packet.village())
                || draft.getLong("edit") != packet.building()) return;
        if (action.equals("discard")) {
            clear(player, village, null);
            return;
        }
        draft.remove("feedback");
        draft.remove("problem");
        String conflict = SurveyDrafts.conflict(player, village, draft);
        if (!conflict.isEmpty()) {
            draft.putString("feedback", conflict);
            publish(player, village, draft, false);
            return;
        }
        switch (action) {
            case "cancel" -> SurveyDrafts.finish(draft);
            case "view" -> {
                if (!draft.contains("corner")) SurveyDrafts.finish(draft);
            }
            case "undo", "redo" -> {
                if (draft.contains("corner")) {
                    if (action.equals("undo")) SurveyDrafts.finish(draft);
                } else draft = SurveyDrafts.restore(player, draft, action.equals("redo"));
            }
            case "check", "save" -> {
                boolean save = action.equals("save");
                String error = validate(new SurveySelection(player, village, draft), save);
                if (save && error.isEmpty()) {
                    clear(player, village, SurveyDrafts.edit(draft));
                    player.displayClientMessage(Text.t("village.survey.saved_editor"), true);
                    return;
                }
                draft.putString("feedback", error);
            }
            case "delete" -> {
                if (!draft.contains("edit")) return;
                if (BuildingZones.removeByPlayer(player, village, packet.building())) {
                    clear(player, village, SurveyDrafts.edit(draft));
                    return;
                }
                draft.putString(
                        "feedback",
                        packet.building() == village.townHallFrame.asLong()
                                ? "townsfolk.survey.hall"
                                : "townsfolk.survey.gone");
            }
            default -> {
                String error = new SurveySelection(player, village, draft).edit(packet);
                if (!error.isEmpty()) {
                    draft.putString("feedback", error);
                    if (action.equals("walk_all")) player.displayClientMessage(Text.t(error), true);
                }
            }
        }
        publish(player, village, draft, false);
    }

    public static boolean pick(ServerPlayer player, UseOnContext context) {
        if (context.getPlayer() != player
                || !player.getItemInHand(context.getHand()).is(ModItems.SURVEY_TOOL.get()))
            return false;
        CompoundTag draft = SurveyDrafts.current(player);
        if (!draft.hasUUID("village")) return false;
        Village village = VillageManager.get(player.serverLevel()).byId(draft.getUUID("village"));
        if (!authorized(player, village)) return false;
        if (draft.getString("mode").equals("view")
                || !SurveyDrafts.conflict(player, village, draft).isEmpty()) return open(player);

        draft.remove("feedback");
        draft.remove("problem");
        String error = new SurveySelection(player, village, draft).pick(context);
        if (!error.isEmpty()) {
            draft.putString("feedback", error);
            player.displayClientMessage(Text.t(error), true);
        }
        // A world pick needs only its outline. The next menu opening sends the full village
        // catalogue.
        send(player, snapshot(player, village, draft, false));
        return true;
    }

    static String validate(SurveySelection selection, boolean save) {
        var draft = selection.draft();
        if (draft.contains("corner")) return "village.survey.finish_corner";
        var areas = selection.areas();
        if (areas.isEmpty()) return "townsfolk.survey.selection";
        BuildingType type = BuildingType.byKey(draft.getString("type"));
        if (type == null) return "village.survey.select_type";
        var village = selection.village();
        if (areas.stream().anyMatch(a -> !SurveyToolItem.allowedArea(village, a)))
            return "townsfolk.survey.no_permission";
        var level = selection.player().serverLevel();
        var edit = SurveyDrafts.edit(draft);
        var entrances = selection.entrances();
        var hints =
                java.util.Arrays.stream(draft.getLongArray("routeHints"))
                        .mapToObj(BlockPos::of)
                        .toList();
        if (hints.stream().anyMatch(p -> areas.stream().noneMatch(a -> a.isInside(p))))
            return "village.survey.bad_hint";
        var spots =
                java.util.Arrays.stream(draft.getLongArray("stallSpots"))
                        .mapToObj(BlockPos::of)
                        .toList();
        if (spots.size() > Building.MAX_STALL_SPOTS) return "townsfolk.survey.limit";
        for (var base : spots)
            if (!selection.validStall(base, spots)) {
                draft.putLong("problem", base.asLong());
                return type == BuildingType.GRAVEYARD
                        ? "village.parish.invalid"
                        : SurveySelection.BAD_STALL;
            }
        BuildingZones.Failure failure;
        if (save) {
            // register performs the same live checks. A successful preview never authorizes a later
            // save.
            var result = BuildingZones.register(level, village, type, edit, areas, entrances);
            if (result.building() != null) {
                result.building().waypoints = hints;
                result.building().stallSpots.clear();
                result.building().stallSpots.addAll(spots);
                if (draft.contains("name")) result.building().rename(draft.getString("name"));
                result.building()
                        .setSurveyLabels(
                                SurveyDrafts.names(draft, false).stream()
                                        .map(Tag::getAsString)
                                        .toList(),
                                SurveyDrafts.names(draft, true).stream()
                                        .map(Tag::getAsString)
                                        .toList());
                return "";
            }
            failure = result.failure();
        } else failure = BuildingZones.check(level, village, type, edit, areas, entrances);
        if (failure == null) return "";
        BlockPos problem =
                BuildingZones.problemPosition(
                        level, village, type, edit, areas, entrances, failure);
        if (problem != null) draft.putLong("problem", problem.asLong());
        return "townsfolk.survey." + failure.name().toLowerCase(Locale.ROOT);
    }

    private static void clear(ServerPlayer player, Village village, @Nullable Long modified) {
        SurveyDrafts.clear(player);
        INSPECTIONS.remove(player);
        var data = new CompoundTag();
        data.putBoolean("clear", true);
        if (modified != null)
            data.put("refreshPin", outline(player, modified, village.buildings.get(modified)));
        send(player, data);
    }

    private static CompoundTag snapshot(
            ServerPlayer player, Village village, CompoundTag draft, boolean open) {
        var data = draft.copy();
        if (open) {
            data.remove("feedback");
            data.remove("problem");
            String conflict = SurveyDrafts.conflict(player, village, draft);
            if (!conflict.isEmpty()) data.putString("feedback", conflict);
        }
        data.putString("villageName", village.name);
        data.putBoolean("open", open);
        data.putBoolean("hasTool", hasTool(player));
        data.putBoolean("undo", draft.contains("corner") || SurveyDrafts.canUndo(player));
        data.putBoolean("redo", !draft.contains("corner") && SurveyDrafts.canRedo(player));
        data.putBoolean(
                "dirty",
                SurveyDrafts.dirty(player.getPersistentData(), draft)
                        || data.getString("feedback").equals("townsfolk.survey.gone")
                        || data.getString("feedback").equals("village.survey.changed"));
        if (!data.contains("index")) data.putInt("index", 0);
        if (!data.contains("target")) data.putString("target", "area");
        if (!data.contains("name")) data.putString("name", "");
        SurveyDrafts.names(data, false);
        SurveyDrafts.names(data, true);
        return data;
    }

    private static void publish(
            ServerPlayer player, Village village, CompoundTag draft, boolean open) {
        var data = snapshot(player, village, draft, open);
        Long edit = SurveyDrafts.edit(draft);
        boolean dirty = data.getBoolean("dirty");
        data.putBoolean(
                "newDraft", edit == null ? dirty : SurveyDrafts.parked(player, village, null));
        var buildings = new ListTag();
        for (Building building : village.buildings.values()) {
            long id = building.framePos.asLong();
            if (edit != null && edit == id && building.enclosed)
                data.putIntArray("floors", BuildingLevels.levels(village, building));
            var entry = new CompoundTag();
            entry.putLong("id", id);
            entry.putString("type", building.type.key());
            entry.putString("name", building.customName());
            entry.putBoolean(
                    "draft",
                    edit != null && edit == id ? dirty : SurveyDrafts.parked(player, village, id));
            entry.put("areas", BuildingZones.saveAreas(building.areas()));
            buildings.add(entry);
        }
        data.put("buildings", buildings);
        if (data.contains("feedback") && data.getString("feedback").isEmpty())
            data.merge(inspect(player, village, draft));
        send(player, data);
    }

    /** A check on opening the menu and one on entering review can arrive in the same tick. */
    private static CompoundTag inspect(ServerPlayer player, Village village, CompoundTag draft) {
        long tick = player.serverLevel().getGameTime();
        var last = INSPECTIONS.get(player);
        if (last != null && tick - last.tick() < 5 && draft.equals(last.draft()))
            return last.points();
        var selection = new SurveySelection(player, village, draft);
        var type = BuildingType.byKey(draft.getString("type"));
        Building sample =
                BuildingZones.inspect(
                        player.serverLevel(),
                        village,
                        type,
                        SurveyDrafts.edit(draft),
                        selection.areas(),
                        selection.entrances());
        var data = new CompoundTag();
        data.putIntArray(
                "points",
                new int[] {
                    sample.entrances().size(),
                    sample.beds.size(),
                    sample.containers.size() + sample.domesticContainers.size(),
                    sample.workstations.size()
                });
        if (type == BuildingType.FARM) data.putInt("plots", sample.workstations.size());
        data.putLongArray("bedPositions", positions(sample.beds.stream()));
        data.putLongArray(
                "storagePositions",
                positions(
                        Stream.concat(
                                sample.containers.stream(), sample.domesticContainers.stream())));
        data.putLongArray("workPositions", positions(sample.workstations.stream()));
        INSPECTIONS.put(player, new Inspection(tick, draft.copy(), data));
        return data;
    }

    private static long[] positions(Stream<BlockPos> points) {
        return points.limit(512).mapToLong(BlockPos::asLong).toArray();
    }

    public static void pin(ServerPlayer player, Building building) {
        var data = outline(player, building.framePos.asLong(), building);
        data.putBoolean("pin", true);
        send(player, data);
    }

    public static void pinGrave(ServerPlayer player, BlockPos pos) {
        var data = outline(player, pos.asLong(), null);
        data.putBoolean("pin", true);
        data.putString("type", BuildingType.GRAVEYARD.key());
        data.put(
                "areas",
                BuildingZones.saveAreas(
                        java.util.List.of(
                                net.minecraft.world.level.levelgen.structure.BoundingBox
                                        .fromCorners(pos, pos.above(4)))));
        send(player, data);
        player.displayClientMessage(Text.t("village.parish.address", pos.toShortString()), true);
    }

    private static CompoundTag outline(ServerPlayer player, long id, @Nullable Building building) {
        var data = new CompoundTag();
        data.putLong("building", id);
        data.putString("dimension", SurveyDrafts.dimension(player));
        if (building != null) {
            data.put("areas", BuildingZones.saveAreas(building.areas()));
            data.put("entrances", BuildingZones.saveEntrances(building.entrances()));
        }
        return data;
    }

    private static void send(ServerPlayer player, CompoundTag data) {
        if (player.connection != null && player.connection.hasChannel(SurveySnapshot.TYPE))
            PacketDistributor.sendToPlayer(player, new SurveySnapshot(data));
    }
}
