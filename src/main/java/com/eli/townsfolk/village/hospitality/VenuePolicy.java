package com.eli.townsfolk.village.hospitality;

import com.eli.townsfolk.village.building.BuildingType;
import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;

/** Settings belong to a physical venue, even when the owner changes. */
public final class VenuePolicy {
    private final BuildingType type;
    public final InnRooms rooms;
    private int capacity, markup = 40;
    private boolean lodging, alcohol, events = true, autoHire = true;

    public VenuePolicy(BuildingType type) {
        this.type = type;
        this.rooms = new InnRooms(type);
        this.lodging = type.hasLodging();
        this.alcohol = type != BuildingType.FAMILY_INN;
    }

    public int capacity() {
        return capacity;
    }

    public int markup() {
        return markup;
    }

    public boolean lodging() {
        return lodging;
    }

    public boolean alcohol() {
        return alcohol;
    }

    public boolean autoHire() {
        return autoHire;
    }

    public boolean events() {
        return events;
    }

    public boolean configure(String key, long value) {
        if (!type.isVenue()) return false;
        if (key.startsWith("room_")) return type.hasLodging() && rooms.rate(key, value);
        switch (key) {
            case "capacity" -> {
                if (value < 0 || value > 128) return false;
                capacity = (int) value;
            }
            case "markup" -> {
                if (value < 0 || value > 100) return false;
                markup = (int) value;
            }
            default -> {
                if (value != 0 && value != 1) return false;
                switch (key) {
                    case "lodging" -> {
                        if (!type.hasLodging()) return false;
                        lodging = value == 1;
                    }
                    case "alcohol" -> {
                        if (type == BuildingType.FAMILY_INN) return false;
                        alcohol = value == 1;
                    }
                    case "events" -> events = value == 1;
                    case "autoHire" -> autoHire = value == 1;
                    default -> {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("capacity", capacity);
        tag.putInt("markup", markup);
        tag.putBoolean("lodging", lodging);
        tag.putBoolean("alcohol", alcohol);
        tag.putBoolean("autoHire", autoHire);
        tag.putBoolean("events", events);
        if (type.hasLodging()) tag.put("Rooms", rooms.save());
        return tag;
    }

    public void load(CompoundTag tag) {
        for (String key : tag.getAllKeys())
            if (!key.equals("Rooms")) configure(key, tag.getLong(key));
        if (type.hasLodging()) rooms.load(tag.getCompound("Rooms"));
    }

    public JsonObject describe() {
        var obj = new JsonObject();
        obj.addProperty("capacity", capacity);
        obj.addProperty("markup", markup);
        if (type.hasLodging()) obj.addProperty("lodging", lodging);
        if (type != BuildingType.FAMILY_INN) obj.addProperty("alcohol", alcohol);
        obj.addProperty("autoHire", autoHire);
        obj.addProperty("events", events);
        return obj;
    }
}
