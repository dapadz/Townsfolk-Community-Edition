package com.eli.townsfolk;

import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Identifies item, block and entity groups that data packs can extend without changing Java code.
 */
public final class TownsfolkTags {
    public static final TagKey<EntityType<?>> LIVESTOCK = entity("livestock");
    public static final TagKey<EntityType<?>> SELLABLE_PETS = entity("sellable_pets");
    public static final TagKey<EntityType<?>> MOUNTS = entity("mounts");
    public static final TagKey<EntityType<?>> GUARD_TARGETS = entity("guard_targets");
    public static final TagKey<EntityType<?>> FRIGHTENING = entity("frightening");
    public static final TagKey<Block> FLOWER_DISPLAYS = block("flower_displays");
    public static final TagKey<Block> SEATS = block("seats");
    public static final TagKey<Block> SHOP_COUNTERS = block("shop_counters");
    public static final TagKey<Block> VILLAGE_STORAGE = block("village_storage");
    public static final TagKey<Block> TILLABLE = block("tillable");
    public static final TagKey<Block> ROADS = block("roads");
    public static final TagKey<Block> WALK_OBSTACLES = block("walk_obstacles");
    public static final TagKey<Block> VINEYARD_ROWS = block("vineyard_rows");

    private TownsfolkTags() {}

    private static TagKey<EntityType<?>> entity(String text) {
        return TagKey.create(Registries.ENTITY_TYPE, Townsfolk.id(text));
    }

    private static TagKey<Block> block(String text) {
        return TagKey.create(Registries.BLOCK, Townsfolk.id(text));
    }

    public static boolean is(Entity entity, TagKey<EntityType<?>> tagKey) {
        return entity != null && entity.getType().is(tagKey);
    }

    public static boolean is(BlockState state, TagKey<Block> tagKey) {
        return state.is(tagKey);
    }
}
