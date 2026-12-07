package com.eli.townsfolk.item;

import com.eli.townsfolk.network.survey.SurveyEdit;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.BuildingZones;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Geometry edits are staged here. Only the server's save action commits a building to the village.
 */
record SurveySelection(ServerPlayer player, Village village, CompoundTag draft) {
    private static final String LIMIT = "townsfolk.survey.limit";
    private static final String SELECTION = "townsfolk.survey.selection";
    private static final String DENIED = "townsfolk.survey.no_permission";

    List<BoundingBox> areas() {
        return BuildingZones.loadAreas(draft.getList("areas", Tag.TAG_INT_ARRAY));
    }

    List<Building.Entrance> entrances() {
        return BuildingZones.loadEntrances(draft.getList("entrances", Tag.TAG_COMPOUND));
    }

    private void focus(boolean door, int index) {
        draft.putString("target", door ? "entrance" : "area");
        draft.putInt("index", index);
    }

    private static boolean valid(int index, int size) {
        return index >= 0 && index < size;
    }

    String edit(SurveyEdit packet) {
        String action = packet.action();
        int index = packet.value();
        if (draft.contains("corner")) {
            // Reopening the menu to inspect the first point must not restart the selection.
            if (action.equals(draft.getString("mode"))
                    && (action.equals("corners") || index == draft.getInt("index"))) return "";
            return "village.survey.finish_corner";
        }
        int areaCount = draft.getList("areas", Tag.TAG_INT_ARRAY).size();
        int doorCount = draft.getList("entrances", Tag.TAG_COMPOUND).size();
        switch (action) {
            case "stall", "remove_stall", "auto_stalls" -> {
                if (!square() && !graveyard()) return SELECTION;
                if (action.equals("stall")) {
                    if (areaCount == 0) return SELECTION;
                    SurveyDrafts.finish(draft);
                    draft.putString("mode", "stall");
                } else {
                    long[] spots = draft.getLongArray("stallSpots");
                    if (!valid(index, spots.length)) return SELECTION;
                    SurveyDrafts.checkpoint(player, draft);
                    if (action.equals("auto_stalls")) draft.remove("stallSpots");
                    else removeStall(spots[index]);
                    SurveyDrafts.finish(draft);
                }
            }
            case "route", "hint", "auto_room" -> {
                if (action.equals("hint") && areaCount == 0
                        || action.equals("auto_room") && (areaCount != 0 || draft.contains("edit")))
                    return SELECTION;
                SurveyDrafts.finish(draft);
                draft.putString("mode", action);
            }
            case "unhint" -> {
                long[] hints = draft.getLongArray("routeHints");
                if (hints.length == 0) return SELECTION;
                SurveyDrafts.checkpoint(player, draft);
                if (hints.length == 1) draft.remove("routeHints");
                else
                    draft.putLongArray(
                            "routeHints", java.util.Arrays.copyOf(hints, hints.length - 1));
                SurveyDrafts.finish(draft);
            }
            case "walk_all" -> {
                return SurveyRoutes.check(this);
            }
            case "corners", "replace", "top", "bottom", "entrances", "move" -> {
                boolean door = action.equals("entrances") || action.equals("move");
                if (action.equals("corners")) {
                    if (areaCount >= BuildingZones.MAX_AREAS) return LIMIT;
                    index = areaCount;
                } else if (action.equals("entrances")) {
                    if (areaCount == 0) return SELECTION;
                    if (doorCount >= BuildingZones.MAX_ENTRANCES) return LIMIT;
                    index = doorCount;
                } else if (!valid(index, door ? doorCount : areaCount)) return SELECTION;
                draft.putString("mode", action);
                focus(door, index);
            }
            case "type" -> {
                if (!valid(index, BuildingType.values().length))
                    return "village.survey.select_type";
                BuildingType type = BuildingType.values()[index];
                boolean hall =
                        draft.contains("edit")
                                && draft.getLong("edit") == village.townHallFrame.asLong();
                if (hall != (type == BuildingType.TOWN_HALL)) return "townsfolk.survey.hall";
                if (!type.key().equals(draft.getString("type"))) {
                    SurveyDrafts.checkpoint(player, draft);
                    draft.putString("type", type.key());
                    draft.remove("stallSpots");
                    SurveyDrafts.finish(draft);
                }
                if (areaCount == 0) {
                    draft.putString("mode", "corners");
                    focus(false, 0);
                }
            }
            case "rename", "area_name", "door_name" -> {
                String name = StringUtil.filterText(packet.name()).strip();
                if (name.length() > Building.NAME_LENGTH) return LIMIT;
                if (action.equals("rename")) {
                    if (!name.equals(draft.getString("name"))) {
                        SurveyDrafts.checkpoint(player, draft);
                        draft.putString("name", name);
                    }
                } else {
                    boolean door = action.equals("door_name");
                    var names = SurveyDrafts.names(draft, door);
                    if (!valid(index, names.size())) return SELECTION;
                    if (!name.equals(names.getString(index))) {
                        SurveyDrafts.checkpoint(player, draft);
                        names.set(index, StringTag.valueOf(name));
                    }
                    SurveyDrafts.finish(draft);
                    focus(door, index);
                }
            }
            case "remove_area", "remove_entrance" -> {
                boolean door = action.equals("remove_entrance");
                var items =
                        door
                                ? draft.getList("entrances", Tag.TAG_COMPOUND)
                                : draft.getList("areas", Tag.TAG_INT_ARRAY);
                if (!valid(index, items.size())) return SELECTION;
                SurveyDrafts.checkpoint(player, draft);
                SurveyDrafts.names(draft, door).remove(index);
                items.remove(index);
                SurveyDrafts.finish(draft);
                focus(door, Math.max(0, Math.min(index, items.size() - 1)));
            }
            case "reverse" -> {
                var entries = entrances();
                if (!valid(index, entries.size())) return SELECTION;
                var entry = entries.get(index);
                setEntrance(
                        entries,
                        index,
                        new Building.Entrance(entry.pos(), entry.facing().getOpposite()));
            }
            case "adjust" -> {
                var boxes = areas();
                if (!valid(index, boxes.size())) return SELECTION;
                var box = boxes.get(index);
                // Signed 16-bit offsets, west, north, east, south.
                long delta = packet.offsets();
                int x0 = box.minX() + (short) (delta >>> 48),
                        z0 = box.minZ() + (short) (delta >>> 32);
                int x1 = box.maxX() + (short) (delta >>> 16), z1 = box.maxZ() + (short) delta;
                if (x0 > x1 || z0 > z1) return SELECTION;
                return setArea(
                        boxes, index, new BoundingBox(x0, box.minY(), z0, x1, box.maxY(), z1));
            }
            default -> {
                return SELECTION;
            }
        }
        return "";
    }

    String pick(UseOnContext context) {
        BlockPos clicked = context.getClickedPos();
        if (!permitted(clicked)) return DENIED;
        if (java.util.Set.of("route", "hint", "auto_room").contains(draft.getString("mode")))
            return SurveyRoutes.pick(this, context);
        int index = draft.getInt("index");
        var boxes = areas();
        String mode = draft.getString("mode");
        switch (mode) {
            case "stall" -> {
                if (!square() && !graveyard()
                        || context.getClickedFace() != net.minecraft.core.Direction.UP)
                    return graveyard() ? "village.parish.invalid" : BAD_STALL;
                BlockPos base = clicked.above();
                long[] spots = draft.getLongArray("stallSpots");
                if (java.util.Arrays.stream(spots).anyMatch(p -> p == base.asLong())) {
                    SurveyDrafts.checkpoint(player, draft);
                    removeStall(base.asLong());
                } else {
                    if (spots.length >= Building.MAX_STALL_SPOTS) return LIMIT;
                    var planned =
                            new java.util.ArrayList<>(
                                    java.util.Arrays.stream(spots).mapToObj(BlockPos::of).toList());
                    planned.add(base);
                    for (var pitch : planned) {
                        if (base.distManhattan(pitch) <= 1 && !validStall(pitch, planned))
                            return graveyard() ? "village.parish.invalid" : BAD_STALL;
                    }
                    SurveyDrafts.checkpoint(player, draft);
                    long[] next = java.util.Arrays.copyOf(spots, spots.length + 1);
                    next[spots.length] = base.asLong();
                    draft.putLongArray("stallSpots", next);
                }
                // Stay in placement mode so a whole row can be marked in one trip.
                return "";
            }
            case "corners", "replace" -> {
                if (mode.equals("corners")) {
                    if (boxes.size() >= BuildingZones.MAX_AREAS) return LIMIT;
                    index = boxes.size();
                } else if (!valid(index, boxes.size())) return SELECTION;
                if (!draft.contains("corner")) {
                    draft.putLong("corner", clicked.asLong());
                    focus(false, index);
                    return "";
                }
                return setArea(
                        boxes,
                        index,
                        BoundingBox.fromCorners(BlockPos.of(draft.getLong("corner")), clicked));
            }
            case "top", "bottom" -> {
                if (!valid(index, boxes.size())) return SELECTION;
                BoundingBox box = boxes.get(index);
                int y0 = mode.equals("bottom") ? clicked.getY() : box.minY();
                int y1 = mode.equals("top") ? clicked.getY() : box.maxY();
                if (y0 > y1) return "village.survey.inverted_height";
                return setArea(
                        boxes,
                        index,
                        new BoundingBox(box.minX(), y0, box.minZ(), box.maxX(), y1, box.maxZ()));
            }
            case "entrances", "move" -> {
                if (boxes.isEmpty()) return SELECTION;
                var entries = entrances();
                if (mode.equals("entrances")) {
                    if (entries.size() >= BuildingZones.MAX_ENTRANCES) return LIMIT;
                    index = entries.size();
                } else if (!valid(index, entries.size())) return SELECTION;
                var entry =
                        SurveyToolItem.candidateEntrance(
                                player.serverLevel(),
                                clicked,
                                context.getClickedFace(),
                                player.getDirection(),
                                boxes);
                if (!permitted(entry.pos())) return DENIED;
                for (int i = 0; i < entries.size(); i++) {
                    if (i != index && entries.get(i).pos().equals(entry.pos()))
                        return "village.survey.duplicate_entrance";
                }
                setEntrance(entries, index, entry);
                return "";
            }
            default -> {
                return SELECTION;
            }
        }
    }

    static final String BAD_STALL = "village.survey.bad_stall";

    private boolean square() {
        return BuildingType.TOWN_SQUARE.key().equals(draft.getString("type"));
    }

    private boolean graveyard() {
        return BuildingType.GRAVEYARD.key().equals(draft.getString("type"));
    }

    private void removeStall(long packed) {
        long[] kept =
                java.util.Arrays.stream(draft.getLongArray("stallSpots"))
                        .filter(p -> p != packed)
                        .toArray();
        if (kept.length == 0) draft.remove("stallSpots");
        else draft.putLongArray("stallSpots", kept);
    }

    boolean validStall(BlockPos base, List<BlockPos> planned) {
        if (!square() && !graveyard()
                || areas().stream().noneMatch(a -> a.isInside(base) || a.isInside(base.below())))
            return false;
        // Already recorded locations may be temporarily occupied, e.g. on market day.
        var existing = draft.contains("edit") ? village.buildings.get(draft.getLong("edit")) : null;
        boolean saved = existing != null && existing.stallSpots.contains(base);
        if (graveyard())
            return saved
                    || permitted(base)
                            && com.eli.townsfolk.village.culture.GravePlan.canMark(
                                    player.serverLevel(), areas(), planned, base);
        return (saved || permitted(base))
                && com.eli.townsfolk.village.economy.Market.canPlaceTent(
                        player.serverLevel(), base, planned, saved);
    }

    private boolean permitted(BlockPos pos) {
        var level = player.serverLevel();
        return !level.isOutsideBuildHeight(pos)
                && level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                && village.territory.distanceSquared(pos, village.townHallFrame) <= 64 * 64;
    }

    private String setArea(List<BoundingBox> boxes, int index, BoundingBox area) {
        if (!SurveyToolItem.withinLimit(area)) return LIMIT;
        if (!SurveyToolItem.allowedArea(village, area)) return DENIED;
        if (index == boxes.size()) boxes.add(area);
        else boxes.set(index, area);
        SurveyDrafts.checkpoint(player, draft);
        draft.put("areas", BuildingZones.saveAreas(boxes));
        SurveyDrafts.finish(draft);
        focus(false, index);
        return "";
    }

    private void setEntrance(List<Building.Entrance> entries, int index, Building.Entrance entry) {
        if (index == entries.size()) entries.add(entry);
        else entries.set(index, entry);
        SurveyDrafts.checkpoint(player, draft);
        draft.put("entrances", BuildingZones.saveEntrances(entries));
        SurveyDrafts.finish(draft);
        focus(true, index);
    }
}
