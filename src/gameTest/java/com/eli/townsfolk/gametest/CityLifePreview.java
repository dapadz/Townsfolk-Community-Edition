package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;

/** Posed wardrobe and animation shots in the isolated resident UI world. */
final class CityLifePreview {
    private static final List<UUID> actors = new ArrayList<>();
    private static final BlockPos SITE = new BlockPos(-28, 64, 18);

    static void clean(ServerLevel level) {
        for (UUID id : actors)
            if (level.getEntity(id) instanceof TownsfolkEntity extra) extra.discard();
        actors.clear();
    }

    static void setUp(ServerPlayer player, boolean bath) {
        var level = player.serverLevel();
        clean(level);
        var center = SITE;
        level.setDayTime(3500);
        for (int x = -6; x <= 6; x++)
            for (int z = -4; z <= 6; z++) {
                var p = center.offset(x, 0, z);
                level.getChunkAt(p);
                for (int y = 0; y <= 5; y++)
                    level.setBlock(p.above(y), Blocks.AIR.defaultBlockState(), 2 | 32);
                boolean wall = Math.abs(x) == 6 || z == -4;
                boolean post = z == -4 && Math.abs(x) % 3 == 0;
                boolean pool = bath && Math.abs(x) <= 4 && (z == -2 || z == -3);
                var floor =
                        bath
                                ? (z == 0 || z == 1
                                        ? Blocks.BAMBOO_MOSAIC
                                        : Blocks.POLISHED_ANDESITE)
                                : x == 0 || Math.abs(x) == 3
                                        ? Blocks.SPRUCE_PLANKS
                                        : Blocks.OAK_PLANKS;
                level.setBlock(p.below(2), Blocks.PRISMARINE_BRICKS.defaultBlockState(), 2);
                level.setBlock(p.below(), (pool ? Blocks.WATER : floor).defaultBlockState(), 2);
                if (wall) {
                    for (int y = 0; y < 5; y++) {
                        var block =
                                post
                                        ? Blocks.STRIPPED_DARK_OAK_LOG
                                        : y == 0
                                                ? Blocks.POLISHED_BLACKSTONE_BRICKS
                                                : y == 4
                                                        ? Blocks.DARK_OAK_PLANKS
                                                        : bath
                                                                ? Blocks.STRIPPED_SPRUCE_LOG
                                                                : Blocks.BOOKSHELF;
                        level.setBlock(p.above(y), block.defaultBlockState(), 2);
                    }
                }
                if (z == -3 && (x == 0 || Math.abs(x) == 3)) {
                    level.setBlock(p.above(4), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    level.setBlock(
                            p.above(3),
                            Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true),
                            2);
                }
                if (z == -1 && Math.abs(x) == 3 || z == -3 && !bath && x == 0) {
                    level.setBlock(p, Blocks.BARREL.defaultBlockState(), 2);
                    level.setBlock(
                            p.above(),
                            (bath ? Blocks.POTTED_FERN : Blocks.POTTED_AZURE_BLUET)
                                    .defaultBlockState(),
                            2);
                }
                if (z == -1 && Math.abs(x) == 2 && bath) {
                    level.setBlock(p, Blocks.WATER_CAULDRON.defaultBlockState(), 2);
                }
                if (z == -1 && Math.abs(x) == 4) {
                    level.setBlock(p, Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                    level.setBlock(p.above(), Blocks.LANTERN.defaultBlockState(), 2);
                }
                if (z == 2 && Math.abs(x) < 4)
                    level.setBlock(
                            p,
                            (bath ? Blocks.CYAN_CARPET : Blocks.RED_CARPET).defaultBlockState(),
                            2);
            }
        for (var prop :
                level.getEntitiesOfClass(
                        net.minecraft.world.entity.item.ItemEntity.class,
                        new net.minecraft.world.phys.AABB(center).inflate(7))) prop.discard();
        for (int i = 0; i < (bath ? 2 : 4); i++) {
            var folk = ModEntities.TOWNSFOLK.get().create(level);
            folk.setUUID(new UUID(0, 800 + i));
            folk.setProfession(bath ? Profession.FARMER : Profession.PENSIONER);
            folk.setFemale(i % 2 == 1);
            folk.setSkin(i);
            folk.setNoAi(true);
            folk.setBathing(bath);
            if (!bath)
                folk.showTrade(
                        i == 0
                                ? Profession.FARMER
                                : i == 3 ? Profession.TEACHER : Profession.UNEMPLOYED);
            if (!bath && i == 2) folk.setAction(TownsfolkEntity.Action.STUDY);
            double x = (i - (bath ? .5 : 1.5)) * (bath ? 1.38 : 1.12);
            float yaw = (float) (x * 11);
            folk.moveTo(center.getX() + .5 + x, center.getY(), center.getZ() + .5, yaw, 0);
            folk.setYHeadRot(yaw);
            folk.setYBodyRot(yaw);
            if (!level.addFreshEntity(folk))
                throw new AssertionError("Could not place preview actor");
            actors.add(folk.getUUID());
        }
        player.teleportTo(
                level,
                center.getX() + .5,
                center.getY() - .18,
                center.getZ() + (bath ? 2.98 : 3.45),
                180,
                10);
    }

    static void portrait(ServerPlayer player, boolean female) {
        var level = player.serverLevel();
        level.setBlock(SITE.offset(0, 3, -3), Blocks.AIR.defaultBlockState(), 2);
        for (var id : actors) {
            var folk = (TownsfolkEntity) level.getEntity(id);
            boolean model = folk.isFemale() == female;
            float yaw = female ? 15 : -15;
            folk.moveTo(SITE.getX() + (model ? .5 : 5.5), SITE.getY(), SITE.getZ() + .5, yaw, 0);
            folk.setYHeadRot(yaw);
            folk.setYBodyRot(yaw);
        }
        player.teleportTo(level, SITE.getX() + .5, SITE.getY() - .28, SITE.getZ() + 2.58, 180, 8);
    }

    static void verify(net.minecraft.client.Minecraft client, boolean bath) {
        int count = 0;
        for (var entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof TownsfolkEntity folk) || !actors.contains(folk.getUUID()))
                continue;
            if (folk.isBathing() != bath || !bath && folk.getProfession() != Profession.PENSIONER)
                throw new AssertionError("Wardrobe flag missing on client");
            count++;
        }
        if (count != (bath ? 2 : 4))
            throw new AssertionError("Expected preview actors, got " + count);
    }
}
