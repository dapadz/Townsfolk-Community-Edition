package com.eli.townsfolk.village.culture;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

/**
 * Settings shared by the ledger, the debug view and the server. Gap zero preserves the old adaptive
 * layout.
 */
public record GraveSettings(
        int axis,
        int target,
        int style,
        int gap,
        int aisle,
        int order,
        boolean family,
        boolean entrance,
        int mode,
        int allowed) {
    public static final GraveSettings DEFAULT = standard(0, 12, 0);
    public static final int ALL = 63;

    public static GraveSettings standard(int axis, int target, int style) {
        return new GraveSettings(axis, target, style, 0, 2, 0, true, false, 0, ALL);
    }

    public boolean permits(int model) {
        return (allowed & 1 << model) != 0;
    }

    public GraveSettings withModels(GraveSettings models) {
        return new GraveSettings(
                axis,
                target,
                models.style,
                gap,
                aisle,
                order,
                family,
                entrance,
                models.mode,
                models.allowed);
    }

    public UUID packet() {
        long options =
                gap
                        | (long) aisle << 2
                        | (long) order << 5
                        | (family ? 128 : 0)
                        | (entrance ? 256 : 0)
                        | (long) mode << 9
                        | (long) allowed << 11;
        return new UUID(options, (long) axis << 16 | (long) target << 8 | style);
    }

    public static @Nullable GraveSettings decode(UUID data, boolean marked) {
        long values = data.getLeastSignificantBits(), options = data.getMostSignificantBits();
        if (values < 0 || values > 0xffffff || options < 0 || options >= 1 << 17) return null;
        int axis = (int) (values >> 16),
                count = (int) (values >> 8) & 255,
                style = (int) values & 255;
        if (axis > (marked ? 6 : 2) || count < 1 || count > 64 || style > 5) return null;
        if (options == 0) return standard(axis, count, style);
        int gap = (int) options & 3,
                aisle = (int) (options >> 2) & 7,
                order = (int) (options >> 5) & 3;
        int mode = (int) (options >> 9) & 3, allowed = (int) (options >> 11);
        if (aisle < 1 || aisle > 4 || order > 2 || mode > 2 || allowed == 0) return null;
        return new GraveSettings(
                axis,
                count,
                style,
                gap,
                aisle,
                order,
                (options & 128) != 0,
                (options & 256) != 0,
                mode,
                allowed);
    }

    void save(CompoundTag row) {
        row.putInt("Axis", axis);
        row.putInt("Target", target);
        row.putInt("Style", style);
        row.putLong("Options", packet().getMostSignificantBits());
    }

    static GraveSettings load(CompoundTag row) {
        var old =
                standard(
                        Math.clamp(row.getInt("Axis"), 0, 6),
                        Math.clamp(row.getInt("Target"), 1, 64),
                        Math.clamp(row.getInt("Style"), 0, 5));
        var plan =
                decode(
                        new UUID(row.getLong("Options"), old.packet().getLeastSignificantBits()),
                        true);
        return plan == null ? old : plan;
    }
}
