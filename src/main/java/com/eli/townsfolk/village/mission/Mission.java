package com.eli.townsfolk.village.mission;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Stores the terms and state of an individual village mission. */
public class Mission {
    public UUID id = UUID.randomUUID();
    public Mission.Kind kind = Mission.Kind.SUPPLY;
    public Component title = Component.empty();
    public Component detail = Component.empty();
    public @Nullable Item want;
    public int count = 1;
    public @Nullable BuildingType building;
    public int killed;
    public @Nullable UUID forWhom;
    public String forName = "";
    public int reward;
    public long posted;
    public long expires;
    public @Nullable UUID takenBy;
    public String takenByName = "";
    public boolean paid;
    public boolean festival;
    public int repute;
    public int standing;
    public boolean toCoffers;

    public boolean isTaken() {
        return this.takenBy != null;
    }

    public boolean expired(long time) {
        return !this.paid && time > this.expires;
    }

    public boolean isComplete(Village village, Player player) {
        return switch (this.kind) {
            case SUPPLY, ERRAND, FAVOUR -> this.carried(player) >= this.count;
            case BUILD -> this.building != null && village.has(this.building);
            case DEFEND -> this.killed >= this.count;
            case AMENDS ->
                    this.want != null
                            ? this.carried(player) >= this.count
                            : (this.building != null
                                    ? village.has(this.building)
                                    : this.killed >= this.count);
        };
    }

    public int carried(Player player) {
        if (this.want == null) {
            return 0;
        }

        int total = 0;

        for (int index = 0; index < player.getInventory().getContainerSize(); index++) {
            ItemStack item = player.getInventory().getItem(index);
            if (this.accepts(item)) {
                total += item.getCount();
            }
        }

        return total;
    }

    private boolean accepts(ItemStack stack) {
        return this.want != null && stack.is(this.want)
                ? !this.toCoffers || !ModComponents.isMarked(stack)
                : false;
    }

    public int collectFrom(Player player) {
        if (this.want == null) {
            return 0;
        }

        int count = this.count;

        for (int index = 0;
                index < player.getInventory().getContainerSize() && count > 0;
                index++) {
            ItemStack item = player.getInventory().getItem(index);
            if (this.accepts(item)) {
                int quantity = Math.min(count, item.getCount());
                item.shrink(quantity);
                if (item.isEmpty()) {
                    player.getInventory().setItem(index, ItemStack.EMPTY);
                }

                count -= quantity;
            }
        }

        return this.count - count;
    }

    public Component progress(Player player) {
        return switch (this.kind) {
            case SUPPLY, ERRAND, FAVOUR ->
                    Text.t(
                            "text.townsfolk.mission.s_s_carried.9e6d01",
                            Math.min(this.count, this.carried(player)),
                            this.count);
            case BUILD -> Component.empty();
            case DEFEND ->
                    Text.t(
                            "text.townsfolk.mission.s_s_driven_off.7b1bda",
                            Math.min(this.count, this.killed),
                            this.count);
            case AMENDS ->
                    this.want != null
                            ? Text.t(
                                    "text.townsfolk.mission.s_s_carried.9e6d01",
                                    Math.min(this.count, this.carried(player)),
                                    this.count)
                            : (this.building != null
                                    ? Component.empty()
                                    : Text.t(
                                            "text.townsfolk.mission.s_s_driven_off.7b1bda",
                                            Math.min(this.count, this.killed),
                                            this.count));
        };
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Kind", this.kind.name());
        Text.save(tag, "Title", this.title);
        Text.save(tag, "Detail", this.detail);
        if (this.want != null) {
            tag.putString("Want", BuiltInRegistries.ITEM.getKey(this.want).toString());
        }

        tag.putInt("Count", this.count);
        if (this.building != null) {
            tag.putString("Building", this.building.name());
        }

        tag.putInt("Killed", this.killed);
        if (this.forWhom != null) {
            tag.putUUID("For", this.forWhom);
        }

        tag.putString("ForName", this.forName);
        tag.putInt("Reward", this.reward);
        tag.putLong("Posted", this.posted);
        tag.putLong("Expires", this.expires);
        if (this.takenBy != null) {
            tag.putUUID("TakenBy", this.takenBy);
        }

        tag.putString("TakenByName", this.takenByName);
        tag.putBoolean("Paid", this.paid);
        tag.putBoolean("Festival", this.festival);
        tag.putInt("Repute", this.repute);
        tag.putInt("Standing", this.standing);
        tag.putBoolean("ToCoffers", this.toCoffers);
        return tag;
    }

    public static Mission load(CompoundTag tag) {
        Mission mission = new Mission();
        if (tag.hasUUID("Id")) mission.id = tag.getUUID("Id");
        mission.kind = Mission.Kind.byName(tag.getString("Kind"));
        mission.title = Text.load(tag, "Title");
        mission.detail = Text.load(tag, "Detail");
        if (tag.contains("Want")) {
            ResourceLocation key = ResourceLocation.tryParse(tag.getString("Want"));
            mission.want = key == null ? null : BuiltInRegistries.ITEM.get(key);
        }

        mission.count = Math.max(1, tag.getInt("Count"));
        if (tag.contains("Building")) {
            try {
                mission.building = BuildingType.valueOf(tag.getString("Building"));
            } catch (IllegalArgumentException illegalArgumentException) {
                mission.building = null;
            }
        }

        mission.killed = tag.getInt("Killed");
        if (tag.hasUUID("For")) {
            mission.forWhom = tag.getUUID("For");
        }

        mission.forName = tag.getString("ForName");
        mission.reward = tag.getInt("Reward");
        mission.posted = tag.getLong("Posted");
        mission.expires = tag.getLong("Expires");
        if (tag.hasUUID("TakenBy")) {
            mission.takenBy = tag.getUUID("TakenBy");
        }

        mission.takenByName = tag.getString("TakenByName");
        mission.paid = tag.getBoolean("Paid");
        mission.festival = tag.getBoolean("Festival");
        mission.repute = tag.getInt("Repute");
        mission.standing =
                tag.contains("Standing")
                        ? tag.getInt("Standing")
                        : (tag.getBoolean("Festival") ? 4 : Missions.standingFor(mission.kind));
        mission.toCoffers = tag.getBoolean("ToCoffers");
        return mission;
    }

    public enum Kind {
        SUPPLY(Text.t("text.townsfolk.mission.supply.222db0")),
        BUILD(Text.t("text.townsfolk.mission.building.9d914b")),
        DEFEND(Text.t("text.townsfolk.mission.defence.af4b84")),
        ERRAND(Text.t("text.townsfolk.mission.errand.76ddf5")),
        FAVOUR(Text.t("text.townsfolk.mission.favour.e6284a")),
        AMENDS(Text.t("text.townsfolk.mission.amends.dc50b9"));

        public final Component displayName;

        Kind(Component displayName) {
            this.displayName = displayName;
        }

        public static Mission.Kind byName(String text) {
            for (Mission.Kind kind : values()) {
                if (kind.name().equals(text)) {
                    return kind;
                }
            }

            return SUPPLY;
        }
    }
}
