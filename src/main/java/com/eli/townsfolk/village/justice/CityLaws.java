package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.entity.Crime;
import com.google.gson.JsonObject;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;

/**
 * Sentencing rules for one town. A ruling snapshots the penalty so later ordinance changes cannot
 * silently change time already being served.
 */
public final class CityLaws {
    public enum Preset {
        LENIENT,
        STANDARD,
        STRICT,
        CUSTOM
    }

    public enum Penalty {
        WARNING,
        FINE,
        SERVICE,
        CUSTODY,
        REVIEW,
        LIFE,
        EXILE,
        EXTENSION
    }

    private final EnumMap<Crime, Penalty> rules = new EnumMap<>(Crime.class);
    private Preset preset;
    private boolean automatic;

    public CityLaws() {
        apply(Preset.STANDARD);
    }

    /** The civil debt process has no fine and cannot authorize capital punishment. */
    public static List<Penalty> choices(Crime crime) {
        return switch (crime) {
            case NONE -> List.of();
            case DEBT -> List.of(Penalty.EXTENSION, Penalty.CUSTODY);
            case PICKPOCKET, DISORDER ->
                    List.of(Penalty.WARNING, Penalty.FINE, Penalty.SERVICE, Penalty.CUSTODY);
            case THEFT -> List.of(Penalty.FINE, Penalty.SERVICE, Penalty.CUSTODY);
            case ASSAULT -> List.of(Penalty.FINE, Penalty.CUSTODY);
            case MURDER -> List.of(Penalty.REVIEW, Penalty.CUSTODY, Penalty.LIFE, Penalty.EXILE);
        };
    }

    public static String key(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    public boolean automatic() {
        return automatic;
    }

    public Preset preset() {
        return preset;
    }

    public Penalty penalty(Crime crime) {
        return rules.getOrDefault(crime, Penalty.REVIEW);
    }

    public void apply(Preset profile) {
        if (profile == Preset.CUSTOM) return;
        preset = profile;
        automatic = profile == Preset.STRICT;
        rules.put(
                Crime.DISORDER,
                switch (profile) {
                    case LENIENT -> Penalty.WARNING;
                    case STRICT -> Penalty.SERVICE;
                    default -> Penalty.FINE;
                });
        rules.put(Crime.PICKPOCKET, profile == Preset.LENIENT ? Penalty.SERVICE : Penalty.CUSTODY);
        rules.put(Crime.THEFT, profile == Preset.LENIENT ? Penalty.SERVICE : Penalty.CUSTODY);
        rules.put(Crime.ASSAULT, Penalty.CUSTODY);
        rules.put(
                Crime.MURDER,
                switch (profile) {
                    case LENIENT -> Penalty.CUSTODY;
                    case STRICT -> Penalty.LIFE;
                    default -> Penalty.REVIEW;
                });
        rules.put(Crime.DEBT, profile == Preset.LENIENT ? Penalty.EXTENSION : Penalty.CUSTODY);
    }

    public boolean change(Crime crime, Penalty penalty) {
        if (!choices(crime).contains(penalty)) return false;
        rules.put(crime, penalty);
        preset = Preset.CUSTOM;
        return true;
    }

    public void automatic(boolean enabled) {
        automatic = enabled;
        preset = Preset.CUSTOM;
    }

    public JsonObject report() {
        var row = new JsonObject();
        row.addProperty("preset", key(preset));
        row.addProperty("automatic", automatic);
        rules.forEach((crime, penalty) -> row.addProperty(crime.key(), key(penalty)));
        return row;
    }

    public CompoundTag save() {
        var nbt = new CompoundTag();
        nbt.putString("Preset", preset.name());
        nbt.putBoolean("Automatic", automatic);
        rules.forEach((crime, penalty) -> nbt.putString(crime.key(), penalty.name()));
        return nbt;
    }

    public void load(CompoundTag nbt) {
        apply(Preset.STANDARD);
        Preset profile;
        try {
            profile = Preset.valueOf(nbt.getString("Preset"));
        } catch (IllegalArgumentException unknown) {
            return;
        }
        if (profile != Preset.CUSTOM) {
            apply(profile);
            return;
        }
        automatic(nbt.getBoolean("Automatic"));
        for (Crime crime : Crime.values()) {
            if (!nbt.contains(crime.key())) continue;
            try {
                change(crime, Penalty.valueOf(nbt.getString(crime.key())));
            } catch (IllegalArgumentException unknown) {
                /* Keep the standard rule for an unknown penalty. */
            }
        }
    }
}
