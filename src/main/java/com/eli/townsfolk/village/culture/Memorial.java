package com.eli.townsfolk.village.culture;

import com.eli.townsfolk.text.Text;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/**
 * FamilyHistory owns the biography. This record survives a lost stone, a remodel or a delayed
 * burial.
 */
final class Memorial {
    final UUID person;
    final Set<UUID> mourners = new LinkedHashSet<>();
    Component epitaph = Component.empty();
    final List<Component> memories = new ArrayList<>();
    long service = -1, cared = -1, candle = -1;
    int age = -1;
    BlockPos yard;
    GravePlan.Plot plot;
    boolean buried, pending, legacy, personalStyle;

    Memorial(UUID person) {
        this.person = person;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("Person", person);
        Text.save(tag, "Epitaph", epitaph);
        var stories = new ListTag();
        memories.forEach(line -> stories.add(StringTag.valueOf(Text.encode(line))));
        tag.put("Memories", stories);
        var guests = new ListTag();
        mourners.forEach(id -> guests.add(NbtUtils.createUUID(id)));
        tag.put("Guests", guests);
        tag.putLong("Service", service);
        tag.putLong("Care", cared);
        tag.putLong("Candle", candle);
        tag.putInt("Age", age);
        tag.putBoolean("Pending", pending);
        if (personalStyle) tag.putBoolean("PersonalStyle", true);
        if (plot != null) {
            tag.putLong("Yard", yard.asLong());
            tag.putLong("Head", plot.head().asLong());
            tag.putInt("Facing", plot.facing().get2DDataValue());
            tag.putBoolean("Buried", buried);
            tag.putBoolean("Legacy", legacy);
        }
        return tag;
    }

    static Memorial load(CompoundTag tag) {
        Memorial entry = new Memorial(tag.getUUID("Person"));
        entry.epitaph = Text.load(tag, "Epitaph");
        var stories = tag.getList("Memories", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(stories.size(), 6); i++)
            entry.memories.add(Text.decode(stories.getString(i)));
        for (Tag guest : tag.getList("Guests", Tag.TAG_INT_ARRAY))
            entry.mourners.add(NbtUtils.loadUUID(guest));
        entry.service = tag.getLong("Service");
        entry.cared = tag.getLong("Care");
        entry.candle = tag.getLong("Candle");
        entry.age = tag.getInt("Age");
        entry.pending = tag.getBoolean("Pending");
        entry.personalStyle = tag.getBoolean("PersonalStyle");
        if (tag.contains("Head")) {
            entry.yard = BlockPos.of(tag.getLong("Yard"));
            entry.plot =
                    new GravePlan.Plot(
                            BlockPos.of(tag.getLong("Head")),
                            Direction.from2DDataValue(tag.getInt("Facing")));
            entry.buried = tag.getBoolean("Buried");
            entry.legacy = tag.getBoolean("Legacy");
        }
        return entry;
    }
}
