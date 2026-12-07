package com.eli.townsfolk.village.building;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;

/** Floors are local to the selected structure. A slab or a lowered entrance is not a new floor. */
public final class BuildingLevels {
    private BuildingLevels() {}

    public static List<Integer> levels(Village village, Building building) {
        Building shell = building.structure();
        var heights = new TreeSet<Integer>();
        collect(shell, heights);
        if (shell.type == BuildingType.APARTMENT_BLOCK)
            for (var b : village.buildings.values()) if (b.complex == shell) collect(b, heights);
        List<Integer> result = new ArrayList<>();
        for (int y : heights) if (result.isEmpty() || y - result.getLast() >= 3) result.add(y);
        return result.isEmpty() ? List.of(shell.doorPos.getY()) : result;
    }

    private static void collect(Building b, TreeSet<Integer> levels) {
        b.entrances().forEach(e -> levels.add(e.pos().getY()));
        if (!b.enclosed) return;
        b.beds.forEach(p -> levels.add(p.getY()));
        // A marker on each step must never create phantom storeys.
        for (int y : b.storeys)
            if (levels.subSet(y - 2, true, y + 2, true).isEmpty()) levels.add(y);
        for (var box : b.areas()) {
            if (box.getYSpan() < 3
                    || levels.stream().anyMatch(y -> y >= box.minY() - 1 && y <= box.maxY() + 1))
                continue;
            levels.add(box.minY() + 1);
        }
    }

    public static void describe(Village v, Building building, JsonObject row) {
        if (building.complex != null) {
            row.addProperty("parent", building.complex.framePos.asLong());
            row.addProperty("flat", building.isApartment());
            if (building.isApartment()) {
                row.addProperty("flatNumber", building.flatNumber);
                row.add("label", Text.json(Text.t("village.book.flatNumber", building.flatNumber)));
            }
        }
        if (!building.enclosed) return;
        var floors = levels(v, building);
        int number = 1;
        for (int y : floors) if (y <= building.doorPos.getY() + 1) number = floors.indexOf(y) + 1;
        row.addProperty("storey", number);
        if (building.complex == null) {
            JsonArray levels = new JsonArray();
            floors.forEach(levels::add);
            row.add("levels", levels);
        }
        if (floors.size() < 2
                && building.complex == null
                && building.type != BuildingType.APARTMENT_BLOCK) return;
        JsonArray points = new JsonArray();
        for (BlockPos bed : building.beds)
            if (building.ownsPointsAt(bed))
                points.add(Text.row(bed.getX(), bed.getY(), bed.getZ(), 0));
        for (BlockPos p : building.waypoints) points.add(Text.row(p.getX(), p.getY(), p.getZ(), 1));
        for (BlockPos p : building.containers)
            if (points.size() < 96) points.add(Text.row(p.getX(), p.getY(), p.getZ(), 2));
        for (BlockPos p : building.seats)
            if (points.size() < 96) points.add(Text.row(p.getX(), p.getY(), p.getZ(), 3));
        row.add("fixtures", points);
    }
}
