package com.eli.townsfolk.village;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootParams.Builder;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/** Saves departing explorers and restores them with their loot when a journey ends. */
final class VillageExpeditions {
    private final VillageManager manager;
    private final ServerLevel level;
    private final VillageSavedData data;

    VillageExpeditions(VillageManager manager, ServerLevel level, VillageSavedData data) {
        this.manager = manager;
        this.level = level;
        this.data = data;
    }

    private record Region(Component name, ResourceKey<LootTable> loot) {}

    private static final Region[] REGIONS =
            new Region[] {
                new Region(
                        Text.t(
                                "text.townsfolk.villagemanager.an_old_dungeon_under_the_hills.10fbf9"),
                        BuiltInLootTables.SIMPLE_DUNGEON),
                new Region(
                        Text.t("text.townsfolk.villagemanager.an_abandoned_mineshaft.5ad6dc"),
                        BuiltInLootTables.ABANDONED_MINESHAFT),
                new Region(
                        Text.t("text.townsfolk.villagemanager.a_pyramid_in_the_desert.d5a553"),
                        BuiltInLootTables.DESERT_PYRAMID),
                new Region(
                        Text.t("text.townsfolk.villagemanager.a_temple_deep_in_the_jungle.e82db5"),
                        BuiltInLootTables.JUNGLE_TEMPLE),
                new Region(
                        Text.t("text.townsfolk.villagemanager.a_wreck_on_the_far_coast.4ce59d"),
                        BuiltInLootTables.SHIPWRECK_TREASURE),
                new Region(
                        Text.t(
                                "text.townsfolk.villagemanager.a_buried_chest_marked_on_an_old_map.582667"),
                        BuiltInLootTables.BURIED_TREASURE),
                new Region(
                        Text.t("text.townsfolk.villagemanager.a_ruined_portal.3a45e1"),
                        BuiltInLootTables.RUINED_PORTAL),
                new Region(
                        Text.t("text.townsfolk.villagemanager.a_raiders_outpost_left_empty.6c5765"),
                        BuiltInLootTables.PILLAGER_OUTPOST)
            };

    void depart(Village village, TownsfolkEntity resident) {
        if (resident.isAlive() && !resident.isRemoved()) {
            if (resident.isPassenger()) {
                resident.stopRiding();
            }

            if (resident.isSleeping()) {
                resident.stopSleeping();
            }

            long day = Calendar.day(this.level);
            CompoundTag tag = new CompoundTag();
            if (resident.save(tag)) {
                CompoundTag currentTag = new CompoundTag();
                currentTag.put("entity", tag);
                currentTag.putUUID("id", resident.getUUID());
                currentTag.putLong("due", day + 2L + this.level.getRandom().nextInt(3));
                currentTag.putString("name", resident.getFullName());
                currentTag.putInt("region", this.level.getRandom().nextInt(REGIONS.length));
                village.expeditions.add(currentTag);
                village.record(
                        day,
                        VillageEvent.Kind.NOTE,
                        Text.t(
                                "text.townsfolk.villagemanager.s_set_off_exploring.63dc35",
                                resident.getFullName()));
                manager.announce(
                        village,
                        manager.oneOf(
                                Text.t(
                                        "text.townsfolk.villagemanager.s_has_set_off_to_explore_the_wide_world_ex.8bcb44",
                                        resident.getFullName()),
                                Text.t(
                                        "text.townsfolk.villagemanager.s_shouldered_a_pack_at_first_light_and_too.f7f8fe",
                                        resident.getFullName()),
                                Text.t(
                                        "text.townsfolk.villagemanager.s_is_away_exploring_nobody_is_quite_sure_w.63efdb",
                                        resident.getFullName()),
                                Text.t(
                                        "text.townsfolk.villagemanager.off_goes_s_out_past_the_last_house_and_gon.d26252",
                                        resident.getFullName())));
                resident.discard();
                this.data.setDirty();
            }
        }
    }

    void welcomeExplorersHome(Village village) {
        if (!village.expeditions.isEmpty()) {
            if (village.townHall() != null
                    && LoadedChunks.contains(this.level, village.townHallFrame)) {
                int count = (int) Math.floorMod(this.level.getDayTime(), 24000L);
                if (count >= village.workStart && count <= 11000) {
                    long day = Calendar.day(this.level);
                    var iterator = village.expeditions.iterator();

                    while (iterator.hasNext()) {
                        CompoundTag tag = iterator.next();
                        if (!tag.contains("type") && tag.getLong("due") <= day) {
                            Vec3 spot =
                                    VillageArrivals.arrive(
                                            this.level,
                                            village,
                                            manager.edgeSpot(village),
                                            ModEntities.TOWNSFOLK.get());
                            if (spot == null)
                                continue; // Keep the saved expedition until there is room to
                            // return.
                            if (EntityType.loadEntityRecursive(
                                            tag.getCompound("entity"),
                                            this.level,
                                            entity -> {
                                                entity.moveTo(spot, entity.getYRot(), 0.0F);
                                                return entity;
                                            })
                                    instanceof TownsfolkEntity resident) {
                                if (this.level.getEntity(resident.getUUID()) != null) {
                                    iterator.remove();
                                } else {
                                    Region region =
                                            REGIONS[
                                                    Math.floorMod(
                                                            tag.getInt("region"), REGIONS.length)];
                                    var stacks = this.treasure(region, BlockPos.containing(spot));
                                    resident.takeFromInventory(TradeTables::isEdible, 64);
                                    int total = 0;

                                    for (ItemStack stack : stacks) {
                                        ItemStack currentStack = resident.addToInventory(stack);
                                        if (currentStack.getCount() < stack.getCount()) {
                                            total++;
                                        }
                                    }

                                    resident.setHealth(
                                            Math.max(
                                                    4.0F,
                                                    resident.getMaxHealth()
                                                            * (0.4F
                                                                    + this.level
                                                                                    .getRandom()
                                                                                    .nextFloat()
                                                                            * 0.6F)));
                                    if (resident.getHunger() < 40) {
                                        resident.feed(10);
                                    }

                                    resident.setLastExpeditionDay(day);
                                    resident.addXp(40 + stacks.size() * 10);
                                    resident.addHappiness(15);
                                    if (this.level.addFreshEntity(resident)) {
                                        iterator.remove();
                                        village.record(
                                                day,
                                                VillageEvent.Kind.NOTE,
                                                Text.t(
                                                        "text.townsfolk.villagemanager.s_came_home_from_s.97d313",
                                                        resident.getFullName(),
                                                        region.name()));
                                        manager.announce(
                                                village,
                                                Text.t(
                                                        "text.townsfolk.villagemanager.s_is_back_from_exploring_s_s.8595ee",
                                                        resident.getFullName(),
                                                        region.name(),
                                                        (total > 0
                                                                ? Text.t(
                                                                        "text.townsfolk.villagemanager.with_s.ec1db8",
                                                                        describe(stacks))
                                                                : Text.t(
                                                                        "text.townsfolk.villagemanager.empty_handed_but_full_of_stories.abaa46"))));
                                        this.data.setDirty();
                                    }
                                }
                            } else {
                                iterator.remove();
                            }
                        }
                    }
                }
            }
        }
    }

    private List<ItemStack> treasure(Region region, BlockPos pos) {
        var loot = new ArrayList<ItemStack>();

        try {
            LootTable lootTable =
                    this.level.getServer().reloadableRegistries().getLootTable(region.loot());
            LootParams lootParams =
                    new Builder(this.level)
                            .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                            .create(LootContextParamSets.CHEST);

            for (ItemStack stack : lootTable.getRandomItems(lootParams)) {
                if (!stack.isEmpty() && loot.size() < 9) {
                    loot.add(stack);
                }
            }
        } catch (Exception exception) {
            Townsfolk.LOGGER.warn("Explorer's loot roll failed: {}", exception.toString());
        }

        return loot;
    }

    private static Component describe(List<ItemStack> stacks) {
        List<Component> items = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (items.size() >= 3) break;
            items.add(Text.t("text.townsfolk.items.count", stack.getCount(), stack.getHoverName()));
        }
        Component description = Text.list(items);
        return stacks.size() > items.size()
                ? Text.t("text.townsfolk.villagemanager.s_and_more.fea86e", description)
                : description;
    }
}
