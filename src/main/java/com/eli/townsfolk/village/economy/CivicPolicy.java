package com.eli.townsfolk.village.economy;

import java.util.EnumMap;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;

/**
 * Server-validated town-wide tariffs and spending limits. Rates are stored by name for save
 * compatibility.
 */
public final class CivicPolicy {
    public enum Setting {
        BATH(25, 5, 100),
        STALL(50, 10, 200),
        STABLE(15, 5, 100),
        BONUS(10, 5, 30),
        RESERVE(2, 1, 7),
        CONTRACT(1, 1, 4);
        public final int initial, step, maximum;

        Setting(int initial, int step, int maximum) {
            this.initial = initial;
            this.step = step;
            this.maximum = maximum;
        }

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final EnumMap<Setting, Integer> settings = new EnumMap<>(Setting.class);

    public int get(Setting field) {
        return settings.getOrDefault(field, field.initial);
    }

    public boolean configure(long field, long value) {
        if (field < 0 || field >= Setting.values().length) return false;
        Setting setting = Setting.values()[(int) field];
        if (value < 0 || value > setting.maximum || value % setting.step != 0) return false;
        settings.put(setting, (int) value);
        return true;
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        settings.forEach((setting, value) -> tag.putInt(setting.key(), value));
        return tag;
    }

    public void load(CompoundTag tag) {
        settings.clear();
        for (Setting setting : Setting.values()) {
            if (tag.contains(setting.key()))
                configure(setting.ordinal(), tag.getInt(setting.key()));
        }
    }
}
