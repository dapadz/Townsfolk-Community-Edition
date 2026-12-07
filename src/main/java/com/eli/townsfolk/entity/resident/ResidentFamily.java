package com.eli.townsfolk.entity.resident;

import static com.eli.townsfolk.entity.TownsfolkEntity.UNKNOWN_BIRTH;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/**
 * Stores local kinship links even when relatives or the village are unloaded. Birth dates use
 * calendar days. The birth cooldown uses absolute game ticks.
 */
public final class ResidentFamily {
    private @Nullable UUID spouse;
    private String spouseName = "";
    private @Nullable UUID motherId;
    private @Nullable UUID fatherId;
    private final List<UUID> children = new ArrayList<>();
    private long birthDay = UNKNOWN_BIRTH;
    private long breedCooldownUntil;

    public @Nullable UUID spouse() {
        return spouse;
    }

    public String spouseName() {
        return spouseName;
    }

    /** The caller links both partners and updates the village household. */
    public void linkSpouse(UUID id, String name) {
        spouse = id;
        spouseName = name;
    }

    public void widow() {
        spouse = null;
        spouseName = "";
    }

    public @Nullable UUID mother() {
        return motherId;
    }

    public @Nullable UUID father() {
        return fatherId;
    }

    public void setParents(UUID father, UUID mother) {
        fatherId = father;
        motherId = mother;
    }

    public List<UUID> children() {
        return children;
    }

    public void addChild(UUID child) {
        if (!children.contains(child)) children.add(child);
    }

    public boolean hasKin() {
        return spouse != null || !children.isEmpty() || motherId != null || fatherId != null;
    }

    /** Check parent, child and sibling links when a full family tree is unavailable. */
    public boolean related(UUID self, ResidentFamily other, UUID otherId) {
        return children.contains(otherId)
                || other.children.contains(self)
                || hasParent(otherId)
                || other.hasParent(self)
                || other.hasParent(motherId)
                || other.hasParent(fatherId);
    }

    private boolean hasParent(@Nullable UUID id) {
        return id != null && (id.equals(motherId) || id.equals(fatherId));
    }

    public long birthDay() {
        return birthDay;
    }

    public void setBirthDay(long day) {
        birthDay = day;
    }

    public int ageDays(long day) {
        return birthDay == UNKNOWN_BIRTH ? -1 : Math.clamp(day - birthDay, 0, Integer.MAX_VALUE);
    }

    public boolean readyAt(long time) {
        return time >= breedCooldownUntil;
    }

    public void startCooldown(long time, RandomSource random) {
        breedCooldownUntil = time + 12000L + random.nextInt(6000);
    }

    /** Keep the flat entity keys used by existing saves. */
    public void save(CompoundTag tag) {
        tag.putLong("BreedCooldown", breedCooldownUntil);
        tag.putLong("BirthDay", this.birthDay);
        tag.putBoolean("BirthKnown", this.birthDay != UNKNOWN_BIRTH);
        if (this.spouse != null) {
            tag.putUUID("Spouse", this.spouse);
            tag.putString("SpouseName", this.spouseName);
        }

        if (this.motherId != null) {
            tag.putUUID("Mother", this.motherId);
        }

        if (this.fatherId != null) {
            tag.putUUID("Father", this.fatherId);
        }

        if (!this.children.isEmpty()) {
            ListTag childIds = new ListTag();

            for (UUID id : this.children) {
                childIds.add(NbtUtils.createUUID(id));
            }

            tag.put("Children", childIds);
        }
    }

    /** The legacy sentinel -1 is also a valid date for an adult born before day zero. */
    public void load(CompoundTag tag) {
        breedCooldownUntil = tag.getLong("BreedCooldown");
        this.birthDay = tag.contains("BirthDay") ? tag.getLong("BirthDay") : UNKNOWN_BIRTH;
        if (this.birthDay == -1L && !tag.getBoolean("BirthKnown")) this.birthDay = UNKNOWN_BIRTH;
        this.spouse = tag.hasUUID("Spouse") ? tag.getUUID("Spouse") : null;
        this.spouseName = tag.getString("SpouseName");
        this.motherId = tag.hasUUID("Mother") ? tag.getUUID("Mother") : null;
        this.fatherId = tag.hasUUID("Father") ? tag.getUUID("Father") : null;
        this.children.clear();
        if (tag.contains("Children")) {
            ListTag childIds = tag.getList("Children", Tag.TAG_INT_ARRAY);

            for (int index = 0; index < childIds.size(); index++) {
                this.children.add(NbtUtils.loadUUID(childIds.get(index)));
            }
        }
    }
}
