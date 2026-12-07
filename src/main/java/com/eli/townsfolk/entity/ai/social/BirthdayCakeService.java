package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.economy.Economy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Sources a single birthday cake, places it inside the home and shares the available slices. */
final class BirthdayCakeService {
    private BirthdayCakeService() {}

    static void tend(ServerLevel level, TownsfolkEntity folk, @Nullable Village village) {
        if (village == null) return;
        long day = Calendar.day(level);
        if (village.cakeDay != day || !village.hasCake()) {
            putOutCake(level, folk, village, day);
            return;
        }
        BlockPos pos = BlockPos.of(village.cakePos);
        if (!level.isLoaded(pos)) return;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof CakeBlock)) {
            village.cakePos = Long.MIN_VALUE;
            return;
        }
        if (folk.position().distanceToSqr(Vec3.atCenterOf(pos)) > 16
                || folk.getRandom().nextFloat() > .22F) return;
        int bites = state.getValue(CakeBlock.BITES);
        if (bites >= 6) {
            level.removeBlock(pos, false);
            village.cakePos = Long.MIN_VALUE;
        } else {
            level.setBlock(pos, state.setValue(CakeBlock.BITES, bites + 1), 3);
        }
        folk.addHappiness(3);
        folk.feed(2);
        level.playSound(
                null,
                folk.blockPosition(),
                SoundEvents.GENERIC_EAT,
                SoundSource.NEUTRAL,
                .8F,
                1.1F);
        level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                pos.getX() + .5,
                pos.getY() + .6,
                pos.getZ() + .5,
                4,
                .2,
                .2,
                .2,
                0);
    }

    private static void putOutCake(
            ServerLevel level, TownsfolkEntity folk, Village village, long time) {
        village.cakeDay = time;
        village.cakePos = Long.MIN_VALUE;
        Building building = village.homeOf(folk.getUUID());
        if (building != null) {
            BlockPos pos = cakeSpot(level, folk, building);
            if (pos != null) {
                ItemStack stack =
                        folk.takeFromInventory(currentStack -> currentStack.is(Items.CAKE), 1);
                if (stack.isEmpty()) {
                    stack = folk.buyFromStorage(village, item -> item.is(Items.CAKE), 1, false);
                }

                if (stack.isEmpty()) {
                    stack = buyCakeFromTrader(level, folk, village);
                }

                if (stack.isEmpty()) {
                    folk.setWorkStatus(
                            Text.t(
                                    "text.townsfolk.gatherforeventgoal.no_cake_to_be_had_for_the_birthday.05b561"));
                } else if (!level.setBlock(pos, Blocks.CAKE.defaultBlockState(), 3)) {
                    folk.addToInventory(stack);
                } else {
                    village.cakePos = pos.asLong();
                    folk.addHappiness(12);
                    level.playSound(
                            null,
                            folk.blockPosition(),
                            SoundEvents.VILLAGER_CELEBRATE,
                            SoundSource.NEUTRAL,
                            1.0F,
                            1.1F);
                }
            }
        }
    }

    private static ItemStack buyCakeFromTrader(
            ServerLevel level, TownsfolkEntity folk, Village village) {
        int price = Economy.sellPrice(new ItemStack(Items.CAKE), 1, 1);
        if (!folk.canAfford(price)) {
            return ItemStack.EMPTY;
        }

        TownsfolkEntity resident = null;
        var iterator =
                village.entities(
                                level,
                                TownsfolkEntity.class,
                                currentResident ->
                                        currentResident.isAlive()
                                                && !currentResident.isChild()
                                                && (currentResident.getProfession()
                                                                == Profession.TRADER
                                                        || currentResident.getProfession()
                                                                == Profession.MERCHANT))
                        .iterator();
        if (iterator.hasNext()) resident = iterator.next();

        if (resident == null) {
            return ItemStack.EMPTY;
        } else {
            int paid = folk.spend(price);
            if (paid < price) {
                folk.credit(paid);
                return ItemStack.EMPTY;
            } else {
                resident.earn(paid);
                return new ItemStack(Items.CAKE, 1);
            }
        }
    }

    private static @Nullable BlockPos cakeSpot(
            ServerLevel level, TownsfolkEntity folk, Building building) {
        BlockPos pos = building.insidePos();
        BlockPos position = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos candidate :
                BlockPos.betweenClosed(pos.offset(-6, -1, -6), pos.offset(6, 2, 6))) {
            if (building.contains(candidate)
                    && level.getBlockState(candidate).isAir()
                    && level.getBlockState(candidate.below())
                            .isFaceSturdy(level, candidate.below(), Direction.UP)
                    && (building.doorPos == null || !(candidate.distSqr(building.doorPos) < 4.0))) {
                boolean besideBed = false;

                for (BlockPos bed : building.beds) {
                    if (candidate.distSqr(bed) < 2.0) {
                        besideBed = true;
                        break;
                    }
                }

                if (!besideBed) {
                    double distanceSquared = candidate.distSqr(folk.blockPosition());
                    if (distanceSquared < bestDistance) {
                        bestDistance = distanceSquared;
                        position = candidate.immutable();
                    }
                }
            }
        }

        return position;
    }
}
