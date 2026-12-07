package com.eli.townsfolk.village.security;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

/**
 * An accepted municipal quote, in hundredths of an emerald. Materials stay with the vendor until
 * delivery. Only work observed in a staffed shop earns time.
 */
final class DefenseOrder {
    enum Kind {
        DOG(BuildingType.PET_PASTURE, Profession.TAMER, 12_000),
        GOLEM(BuildingType.FORGE, Profession.BLACKSMITH, 16_000);

        final BuildingType site;
        final Profession role;
        final int duration;

        Kind(BuildingType site, Profession role, int duration) {
            this.site = site;
            this.role = role;
            this.duration = duration;
        }
    }

    final Kind kind;
    final long site;
    final int amount;
    final @Nullable UUID wolf;
    int worked;

    DefenseOrder(Kind kind, long site, int amount, @Nullable UUID wolf) {
        this.kind = kind;
        this.site = site;
        this.amount = amount;
        this.wolf = wolf;
    }

    boolean advance(int elapsed) {
        worked = Math.min(kind.duration, worked + elapsed);
        return worked == kind.duration;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putLong("Site", site);
        tag.putInt("Quote", amount);
        tag.putInt("Work", worked);
        if (wolf != null) tag.putUUID("Wolf", wolf);
        return tag;
    }

    static @Nullable DefenseOrder read(Kind kind, CompoundTag tag) {
        if (!tag.contains("Site") || tag.getInt("Quote") < 1 || tag.getInt("Quote") > 100_000)
            return null;
        UUID wolf = tag.hasUUID("Wolf") ? tag.getUUID("Wolf") : null;
        if ((kind == Kind.DOG) != (wolf != null)) return null;
        var order = new DefenseOrder(kind, tag.getLong("Site"), tag.getInt("Quote"), wolf);
        order.worked = Math.clamp(tag.getInt("Work"), 0, kind.duration);
        return order;
    }
}
