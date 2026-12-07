package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Only compiled into the development gameTest source set; never included in the distributable jar.
 */
@EventBusSubscriber(modid = "townsfolk")
public final class ClientValidationScene {
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!Boolean.getBoolean("townsfolk.validationScene")
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        long existing =
                level.getEntitiesOfClass(
                                TownsfolkEntity.class,
                                new net.minecraft.world.phys.AABB(-20, 63, -4, 20, 69, 24),
                                f -> f.getTags().contains("townsfolk_validation"))
                        .size();
        if (existing > 0) {
            Townsfolk.LOGGER.info(
                    "Validation scene reloaded: {} saved profession models", existing);
            return;
        }
        level.setDayTime(6000);
        for (int x = -20; x <= 20; x++)
            for (int z = -4; z <= 24; z++) {
                level.setBlock(new BlockPos(x, 63, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                for (int y = 64; y <= 68; y++)
                    level.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
            }
        player.setGameMode(GameType.CREATIVE);
        player.teleportTo(level, .5, 64, 0, 0, 0);
        int index = 0;
        for (Profession profession : Profession.values())
            if (profession.hasServiceSupplies()) {
                TownsfolkEntity folk = ModEntities.TOWNSFOLK.get().create(level);
                folk.setNoAi(true);
                folk.setProfession(profession);
                folk.setFemale(index % 2 == 0);
                folk.moveTo(-12 + (index % 9) * 3, 64, 8 + (index / 9) * 4, 180, 0);
                if (profession == Profession.DANCER) folk.setAction(TownsfolkEntity.Action.DANCE);
                folk.addTag("townsfolk_validation");
                level.addFreshEntity(folk);
                index++;
            }
        level.setBlock(new BlockPos(0, 64, 5), ModBlocks.MILLSTONE.get().defaultBlockState(), 3);
        level.setBlock(new BlockPos(2, 63, 5), Blocks.FARMLAND.defaultBlockState(), 3);
        level.setBlock(
                new BlockPos(2, 64, 5),
                ModBlocks.GRAPE_CROP.get().defaultBlockState().setValue(CropBlock.AGE, 7),
                3);
        Townsfolk.LOGGER.info(
                "Validation scene ready: {} profession models, millstone and mature grapes", index);
    }
}
