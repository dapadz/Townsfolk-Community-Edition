package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.guard.GuardPatrolGoal;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.security.WatchOrders;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A reproducible street with two crossroads and a river in the disposable watch client world. */
final class WatchStreetFixture {
    private WatchStreetFixture() {}

    static List<BlockPos> loop() {
        return List.of(at(11, 0), at(11, -4), at(-11, -4), at(-11, 0), at(-11, 5), at(11, 5));
    }

    private static BlockPos at(int x, int z) {
        return new BlockPos(x, 64, z);
    }

    private static void set(ServerLevel level, int x, int y, int z, Block block) {
        level.setBlock(new BlockPos(x, 64 + y, z), block.defaultBlockState(), 2);
    }

    static void build(ServerLevel level, Village v, TownsfolkEntity guard) {
        level.setDayTime(3500);
        level.setWeatherParameters(12000, 0, false, false);
        for (int x = -32; x <= 32; x++)
            for (int z = -24; z <= 24; z++) {
                boolean water = x >= 15 && x <= 19;
                boolean road = Math.abs(z) <= 1 || z == -4 || z == 5 || Math.abs(x) == 11 || x == 0;
                Block block =
                        water
                                ? (Math.abs(z) <= 1 ? Blocks.SPRUCE_PLANKS : Blocks.WATER)
                                : road
                                        ? (Math.floorMod(x + 3 * z, 7) == 0
                                                ? Blocks.PACKED_MUD
                                                : Blocks.OAK_PLANKS)
                                        : Blocks.GRASS_BLOCK;
                set(level, x, -1, z, block);
            }
        for (int x : new int[] {-24, -16, -8, 0, 8, 24}) {
            for (int z : new int[] {-18, -10, 10, 19}) home(level, x, z);
        }
        for (int z : new int[] {-16, -8, -3, 4, 12, 17}) {
            for (int x : new int[] {-28, -13, 13, 22, 29}) {
                if (z == -3 || z == 4) {
                    set(level, x, 0, z, Blocks.STONE_BRICKS);
                    set(level, x, 1, z, Blocks.SPRUCE_FENCE);
                    set(level, x, 2, z, Blocks.LANTERN);
                } else {
                    for (int i = 0; i < 5; i++) set(level, x, i, z, Blocks.OAK_LOG);
                    for (int a = -2; a <= 2; a++)
                        for (int b = -2; b <= 2; b++) {
                            int reach = Math.abs(a) + Math.abs(b);
                            if (reach > 3) continue;
                            var pos = at(x + a, z + b).above(6 - reach / 2);
                            level.setBlock(
                                    pos,
                                    Blocks.OAK_LEAVES
                                            .defaultBlockState()
                                            .setValue(
                                                    net.minecraft.world.level.block.LeavesBlock
                                                            .PERSISTENT,
                                                    true),
                                    2);
                        }
                }
            }
        }
        for (int x : new int[] {-8, -4, 4, 8})
            for (int z : new int[] {-2, 2}) {
                set(level, x, 0, z, Blocks.SPRUCE_PLANKS);
                set(level, x, 1, z, z == 2 ? Blocks.POTTED_POPPY : Blocks.POTTED_DANDELION);
            }
        guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        guard.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        var routes = v.watch.routes;
        int id = routes.publish(level, v, 0, 0, "Северный квартал", WatchOrders.Shift.ALL, loop());
        if (id <= 0 || !routes.assign(level, v, guard.getUUID(), id))
            throw new AssertionError("Fixture street rejected");
        routes.publish(
                level, v, 0, 0, "Мост", WatchOrders.Shift.DAY, List.of(at(14, 0), at(20, 0)));
        routes.publish(
                level,
                v,
                0,
                0,
                "Площадь",
                WatchOrders.Shift.NIGHT,
                List.of(at(-7, 0), at(7, 0), at(7, 5), at(-7, 5)));
    }

    private static void home(ServerLevel level, int x, int z) {
        int front = z < 0 ? 1 : -1;
        for (int a = -3; a <= 3; a++)
            for (int b = -2; b <= 2; b++) {
                if (Math.abs(a) == 3 || Math.abs(b) == 2) {
                    for (int h = 0; h < 4; h++) {
                        if (b == front * 2 && a == 0 && h < 2) continue;
                        set(
                                level,
                                x + a,
                                h,
                                z + b,
                                Math.abs(a) == 3
                                        ? Blocks.SPRUCE_LOG
                                        : h == 1 && Math.abs(a) == 2
                                                ? Blocks.GLASS
                                                : Blocks.WHITE_TERRACOTTA);
                    }
                }
                set(
                        level,
                        x + a,
                        4 + 2 - Math.abs(b),
                        z + b,
                        x % 16 == 0 ? Blocks.BRICKS : Blocks.DEEPSLATE_TILES);
            }
    }

    /** Exercise live navigation before switching the client to the normal debug renderer. */
    static GuardPatrolGoal inspect(ServerPlayer player, Village v, TownsfolkEntity guard) {
        player.teleportTo(player.serverLevel(), -5, 69.0, -2.5, -78, 31);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        guard.moveTo(2.5, 64, .5, -90, 0);
        guard.setOnGround(true);
        var goal = new GuardPatrolGoal(guard);
        goal.start();
        goal.tick();
        if (v.watch.trace(guard.getUUID()) == null || guard.activeRoute() == null)
            throw new AssertionError("Missing live patrol path");
        return goal;
    }
}
