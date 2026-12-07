package com.eli.townsfolk.village.book;

import com.eli.townsfolk.network.book.BookPage;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.logistics.StorageAccess;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import net.minecraft.server.level.ServerLevel;

/** Details for the ledger. Only totals are exposed for personal storage. */
public final class BookPlaces {
    private BookPlaces() {}

    public static void describe(ServerLevel level, Village village, JsonObject report) {
        describe(level, village, report, BookPage.ALL);
    }

    static void describe(ServerLevel level, Village village, JsonObject report, BookPage page) {
        for (var entry : report.getAsJsonArray("buildings")) {
            var row = entry.getAsJsonObject();
            Building b = village.buildings.get(row.get("id").getAsLong());
            if (b == null || !row.get("loaded").getAsBoolean()) continue;
            boolean details = page.buildingDetails(b.framePos.asLong());
            if (!page.overview() && !details) continue;
            var chests = new ArrayList<>(b.containers);
            chests.addAll(b.domesticContainers);
            int used = 0, capacity = 0;
            for (var pos : StorageAccess.positions(level, chests)) {
                var store = StorageAccess.container(level, pos);
                if (store == null) continue;
                capacity += store.getContainerSize();
                for (int i = 0; i < store.getContainerSize(); i++)
                    if (!store.getItem(i).isEmpty()) used++;
            }
            row.addProperty("storageUsed", used);
            row.addProperty("storageSlots", capacity);
            if (!details || Husbandry.managed(b.type))
                continue; // Already covered by PenSettings.describe.
            int production =
                    switch (b.type) {
                        case KITCHEN -> AgriculturalDemand.mealTarget(level, village, b);
                        case MILL -> AgriculturalDemand.flourTarget(village);
                        case BAKERY -> AgriculturalDemand.breadTarget(village);
                        default -> -1;
                    };
            if (production >= 0) {
                row.addProperty("productionTarget", production);
                row.addProperty("foodNeed", village.additionalMeals);
            }
            if (b.type == BuildingType.FARM) {
                row.addProperty("plots", b.workstations.size());
                continue;
            }
            var counts = new LinkedHashMap<String, Integer>();
            for (var pos : b.workstations) {
                if (!LoadedChunks.contains(level, pos)) continue;
                var block = level.getBlockState(pos);
                if (!block.isAir())
                    counts.merge(block.getBlock().getDescriptionId(), 1, Integer::sum);
            }
            var fixtures = new JsonArray();
            counts.forEach((key, count) -> fixtures.add(Text.row(key, count)));
            if (!fixtures.isEmpty()) row.add("fixtures", fixtures);
        }
    }
}
