package com.eli.townsfolk.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityType.Builder;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registers persistent block entity types and their supported blocks. */
public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "townsfolk");
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<GravestoneEntity>>
            GRAVESTONE =
                    TYPES.register(
                            "gravestone",
                            () ->
                                    Builder.of(GravestoneEntity::new, ModBlocks.GRAVESTONE.get())
                                            .build(null));

    private ModBlockEntities() {}
}
