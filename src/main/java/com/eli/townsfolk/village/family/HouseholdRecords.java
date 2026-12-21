package com.eli.townsfolk.village.family;

import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.family.FamilyHousing.Family;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Reads and writes household membership, balances and bed reservations using the original world
 * keys.
 */
final class HouseholdRecords {
    private HouseholdRecords() {}

    static CompoundTag save(Collection<Family> households) {
        var tag = new CompoundTag();
        var rows = new ListTag();
        for (Family family : households) {
            var row = new CompoundTag();
            row.putUUID("Father", family.father);
            row.putUUID("Mother", family.mother);
            row.putBoolean("Married", family.married);
            row.putInt("Balance", family.balance);
            row.putInt("FatherTenths", family.fatherTenths);
            row.putInt("MotherTenths", family.motherTenths);
            row.putLong("Review", family.checkedDay);
            row.putInt("Crisis", family.unhappyDays);
            row.putInt("WeddingDelays", family.weddingDelays);
            row.putLong("WeddingRetry", family.weddingRetry);
            row.putLong("NextBirthDay", family.nextBirthDay);
            if (family.home != null) row.putLong("Home", family.home);
            row.putLongArray("Reserved", family.held.stream().mapToLong(Long::longValue).toArray());
            var members = new ListTag();
            family.members.forEach(id -> members.add(net.minecraft.nbt.NbtUtils.createUUID(id)));
            row.put("Members", members);
            Text.save(row, "Request", family.request);
            rows.add(row);
        }
        tag.put("Households", rows);
        return tag;
    }

    static void load(
            CompoundTag tag,
            Map<UUID, Family> families,
            java.util.function.BiConsumer<Family, BlockPos> reserve) {
        for (Tag raw : tag.getList("Households", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            if (!row.hasUUID("Father") || !row.hasUUID("Mother")) continue;
            var family = new Family(row.getUUID("Father"), row.getUUID("Mother"));
            family.married = row.getBoolean("Married");
            family.balance = Math.max(0, row.getInt("Balance"));
            family.fatherTenths = Math.clamp(row.getInt("FatherTenths"), 0, 9);
            family.motherTenths = Math.clamp(row.getInt("MotherTenths"), 0, 9);
            family.checkedDay = row.contains("Review") ? row.getLong("Review") : Long.MIN_VALUE;
            family.unhappyDays = row.getInt("Crisis");
            family.weddingDelays = row.getInt("WeddingDelays");
            family.weddingRetry = row.getLong("WeddingRetry");
            family.nextBirthDay = row.contains("NextBirthDay") ? row.getLong("NextBirthDay") : -1;
            if (row.contains("Home")) family.home = row.getLong("Home");
            for (long bed : row.getLongArray("Reserved")) reserve.accept(family, BlockPos.of(bed));
            for (Tag member : row.getList("Members", Tag.TAG_INT_ARRAY))
                family.members.add(net.minecraft.nbt.NbtUtils.loadUUID(member));
            family.request = Text.load(row, "Request");
            families.put(family.father, family);
        }
    }
}
