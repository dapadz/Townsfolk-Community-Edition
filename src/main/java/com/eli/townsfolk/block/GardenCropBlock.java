package com.eli.townsfolk.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.CropBlock;

/** The registered seed item also places this crop. */
public final class GardenCropBlock extends CropBlock {
    public static final MapCodec<GardenCropBlock> CODEC = simpleCodec(GardenCropBlock::new);

    public GardenCropBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends CropBlock> codec() {
        return CODEC;
    }

    @Override
    protected ItemLike getBaseSeedId() {
        return asItem();
    }
}
