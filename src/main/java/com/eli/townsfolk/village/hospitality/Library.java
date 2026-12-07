package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingScanner;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonObject;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;

/** Public reading hours in local clock hours. The old production jobs keep their own schedules. */
public final class Library {
    private int start = 8, end = 21;
    private boolean children = true;

    public boolean open(long time, boolean child) {
        if (child && !children) return false;
        int hour = (int) (Math.floorMod(time, 24000L) / 1000 + 6) % 24;
        return start == end
                || (start < end ? hour >= start && hour < end : hour >= start || hour < end);
    }

    public boolean configure(String key, long next) {
        if (next < 0 || next > 23) return false;
        switch (key) {
            case "library_start" -> start = (int) next;
            case "library_end" -> end = (int) next;
            case "library_children" -> {
                if (next > 1) return false;
                children = next == 1;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("From", start);
        tag.putInt("To", end);
        tag.putBoolean("Children", children);
        return tag;
    }

    public void load(CompoundTag tag) {
        if (tag.contains("From")) configure("library_start", tag.getInt("From"));
        if (tag.contains("To")) configure("library_end", tag.getInt("To"));
        if (tag.contains("Children")) children = tag.getBoolean("Children");
    }

    public static boolean books(ServerLevel level, BlockPos shelf) {
        if (!LoadedChunks.contains(level, shelf)) return false;
        var block = level.getBlockState(shelf);
        return block.is(Blocks.BOOKSHELF)
                || block.is(Blocks.CHISELED_BOOKSHELF)
                        && ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.stream()
                                .anyMatch(block::getValue);
    }

    public static int interest(int intellect) {
        return intellect <= 5 ? 4 : intellect <= 10 ? 16 : intellect <= 15 ? 40 : 72;
    }

    public void describe(ServerLevel level, Village town, Building b, JsonObject out) {
        out.addProperty("library_start", start);
        out.addProperty("library_end", end);
        out.addProperty("library_children", children);
        out.addProperty("libraryOpen", open(level.getDayTime(), false));
        if (!BuildingScanner.contentsLoaded(level, b)) return;
        var floor = VenueInterior.floor(level, b);
        var claimed = new HashSet<BlockPos>();
        int readers = 0;
        for (var reader : town.residents()) {
            if (reader.getClaimedSeat() != null) claimed.add(reader.getClaimedSeat());
            if (reader.getAction() == TownsfolkEntity.Action.STUDY
                    && b.ownsPointsAt(reader.blockPosition())) readers++;
        }
        int seats = 0, free = 0;
        for (var seat : b.seats) {
            if (!floor.contains(seat) || !SitGoal.isSeat(level.getBlockState(seat))) continue;
            seats++;
            if (!claimed.contains(seat) && !SeatEntity.occupied(level, seat)) free++;
        }
        out.addProperty("readers", readers);
        out.addProperty("readingSeats", seats);
        out.addProperty("freeSeats", free);
        out.addProperty("books", b.workstations.stream().anyMatch(p -> books(level, p)));
    }
}
