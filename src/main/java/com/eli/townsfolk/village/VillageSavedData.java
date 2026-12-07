package com.eli.townsfolk.village;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedData.Factory;

/**
 * Persists the villages of a single server dimension. Runtime indexes and live entity references
 * are rebuilt separately.
 */
public class VillageSavedData extends SavedData {
    public static final String NAME = "townsfolk_villages";
    public final Map<UUID, Village> villages = new LinkedHashMap<>();

    public static VillageSavedData get(ServerLevel level) {
        return level.getDataStorage()
                .computeIfAbsent(
                        new Factory<>(VillageSavedData::new, VillageSavedData::load, null),
                        "townsfolk_villages");
    }

    public static VillageSavedData load(CompoundTag tag, Provider provider) {
        VillageSavedData villageSavedData = new VillageSavedData();
        ListTag list = tag.getList("villages", 10);

        for (int index = 0; index < list.size(); index++) {
            Village village = Village.load(list.getCompound(index));
            villageSavedData.villages.put(village.id, village);
        }

        return villageSavedData;
    }

    @Override
    public CompoundTag save(CompoundTag tag, Provider provider) {
        ListTag rows = new ListTag();

        for (Village village : this.villages.values()) {
            rows.add(village.save());
        }

        tag.put("villages", rows);
        return tag;
    }

    @Override
    public boolean isDirty() {
        return true;
    }
}
