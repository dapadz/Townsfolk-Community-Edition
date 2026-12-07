package com.eli.townsfolk.block;

import com.eli.townsfolk.item.ModItems;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.CropBlock;

/** Defines the grape plant's growth and harvest behavior. */
public final class GrapeCropBlock extends CropBlock {
    public static final MapCodec<GrapeCropBlock> CODEC = simpleCodec(GrapeCropBlock::new);

    public GrapeCropBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends CropBlock> codec() {
        return CODEC;
    }

    @Override
    protected ItemLike getBaseSeedId() {
        return ModItems.GRAPE_SEEDS.get();
    }
}
