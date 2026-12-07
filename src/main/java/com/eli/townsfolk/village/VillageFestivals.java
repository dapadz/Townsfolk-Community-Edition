package com.eli.townsfolk.village;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.FestivalGoods;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.work.VillageAgenda;
import com.eli.townsfolk.world.LoadedChunks;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.item.component.FireworkExplosion.Shape;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Manages public celebrations, temporary market stalls, festival food and fireworks. */
final class VillageFestivals {
    private final VillageManager manager;
    private final ServerLevel level;
    private final VillageSavedData data;

    VillageFestivals(VillageManager manager, ServerLevel level, VillageSavedData data) {
        this.manager = manager;
        this.level = level;
        this.data = data;
    }

    void keepFestival(Village village, long time) {
        Calendar.Festival festival = Calendar.festivalOn(time);
        if (festival != null) {
            if (village.lastFestivalDay != time) {
                long timestamp = this.level.getDayTime() % 24000L;
                if (timestamp >= Events.festivalWindow(village)[0]) {
                    village.lastFestivalDay = time;
                    village.record(
                            time,
                            VillageEvent.Kind.FESTIVAL,
                            Text.t(
                                    "text.townsfolk.villagemanager.s_kept.acf2ff",
                                    festival.displayName));
                    manager.announce(
                            village, Text.join(festival.displayName, ": ", festival.blurb));

                    for (TownsfolkEntity resident : village.residents()) {
                        resident.addHappiness(20);
                    }

                    manager.ringBell(village);
                    this.data.setDirty();
                }
            }
        }
    }

    private void clearCake(Village village) {
        if (village.hasCake()) {
            long day = Calendar.day(this.level);
            int count = (int) Math.floorMod(this.level.getDayTime(), 24000L);
            int[] counts = Events.birthdayWindow(village, day);
            boolean enabled = village.cakeDay != day || count >= counts[1];
            if (enabled) {
                BlockPos pos = BlockPos.of(village.cakePos);
                if (this.level.isLoaded(pos)) {
                    if (this.level.getBlockState(pos).getBlock() instanceof CakeBlock) {
                        this.level.removeBlock(pos, false);
                    }

                    village.cakePos = Long.MIN_VALUE;
                    this.data.setDirty();
                }
            }
        }
    }

    void stockTheStalls(Village village) {
        this.clearCake(village);
        if (village.townHall() != null
                && LoadedChunks.contains(this.level, village.townHallFrame)) {
            long day = Calendar.day(this.level);
            Calendar.Festival festival = Calendar.festivalOn(day);
            Calendar.Festival festival2 =
                    festival != null ? festival : Calendar.festivalOn(day + 1L);
            if (festival2 == null) {
                this.clearTheStalls(village, day);
            } else {
                village.stallDay = day;
                int count = (int) Math.floorMod(this.level.getDayTime(), 24000L);
                if (count >= village.workStart && count <= 12800) {
                    for (FestivalGoods.Good good : FestivalGoods.forFestival(festival2)) {
                        // Venue stock is bought from real producers and belongs to the keeper.
                        if (good.maker() == Profession.TAVERN_KEEPER) continue;
                        if (good.item() == com.eli.townsfolk.item.ModItems.HARVEST_LOAF.get()
                                && village.buildingsOf(BuildingType.BAKERY).stream()
                                        .anyMatch(b -> Shops.keeper(village, b) != null)) continue;
                        TownsfolkEntity resident = null;

                        for (TownsfolkEntity currentResident : village.residents()) {
                            if (currentResident.getProfession() == good.maker()
                                    && !currentResident.isChild()
                                    && currentResident.isAlive()) {
                                resident = currentResident;
                                break;
                            }
                        }

                        if (resident != null) {
                            Building building = null;

                            for (Building site : village.workplaces(good.maker())) {
                                if (Shops.keeper(village, site) == resident) {
                                    building = site;
                                    break;
                                }
                            }

                            if (building == null) {
                                building =
                                        village.nearest(
                                                good.maker().workplace, resident.blockPosition());
                            }

                            if (building != null) {
                                BlockPos pos =
                                        Shops.ensureChest(this.level, village, building, resident);
                                if (pos != null
                                        && Shops.count(
                                                        this.level,
                                                        building,
                                                        stack -> stack.is(good.item()))
                                                < 16
                                        && Shops.hasRoom(
                                                this.level,
                                                building,
                                                new ItemStack(good.item(), 4))) {
                                    int amount = good.price() / 3;
                                    if (resident.canAfford(amount * 4)) {
                                        village.earn(this.level, resident.spend(amount * 4));
                                        ItemStack currentStack = new ItemStack(good.item(), 4);
                                        ModComponents.mark(currentStack);
                                        ItemStack stack2 =
                                                Shops.putBack(this.level, building, currentStack);
                                        if (!stack2.isEmpty()) {
                                            resident.addToInventory(stack2);
                                        }

                                        resident.addXp(6);
                                        resident.addHappiness(1);
                                        this.level.sendParticles(
                                                ParticleTypes.HAPPY_VILLAGER,
                                                pos.getX() + 0.5,
                                                pos.getY() + 1.1,
                                                pos.getZ() + 0.5,
                                                4,
                                                0.3,
                                                0.3,
                                                0.3,
                                                0.0);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private void clearTheStalls(Village village, long time) {
        if (village.stallDay >= 0L && village.stallDay < time) {
            boolean enabled = true;

            for (Building building : village.buildings.values()) {
                if (!building.type.isVenue()
                        && building.type != BuildingType.BAKERY
                        && Shops.isShopType(building.type)
                        && !building.containers.isEmpty()) {
                    if (!building.shopBusy
                            && LoadedChunks.contains(this.level, building.framePos)) {
                        for (int index = 0; index < 16; index++) {
                            ItemStack stack =
                                    Shops.take(this.level, building, FestivalGoods::isFestival, 64);
                            if (stack.isEmpty()) {
                                break;
                            }
                        }
                    } else {
                        enabled = false;
                    }
                }
            }

            if (enabled) {
                village.stallDay = -1L;
            }

            this.data.setDirty();
        }
    }

    private static DyeColor[] palette(Calendar.Festival festival) {
        return switch (festival) {
            case NEW_YEAR -> new DyeColor[] {DyeColor.WHITE, DyeColor.YELLOW, DyeColor.LIGHT_BLUE};
            case EASTER ->
                    new DyeColor[] {DyeColor.YELLOW, DyeColor.PINK, DyeColor.LIME, DyeColor.WHITE};
            case SPRING_FAIR ->
                    new DyeColor[] {
                        DyeColor.PINK, DyeColor.LIME, DyeColor.YELLOW, DyeColor.LIGHT_BLUE
                    };
            case MIDSUMMER -> new DyeColor[] {DyeColor.ORANGE, DyeColor.YELLOW, DyeColor.RED};
            case HARVEST ->
                    new DyeColor[] {DyeColor.ORANGE, DyeColor.BROWN, DyeColor.YELLOW, DyeColor.RED};
            case ALL_SOULS -> new DyeColor[] {DyeColor.BLACK, DyeColor.GRAY, DyeColor.PURPLE};
            case CHRISTMAS -> new DyeColor[] {DyeColor.RED, DyeColor.GREEN, DyeColor.WHITE};
        };
    }

    void festivalTick(Village village) {
        long day = Calendar.day(this.level);
        int time = Math.floorMod(this.level.getDayTime(), 24000);
        int opened = Market.update(this.level, village, day, time);
        if (opened > 0 && Market.isMarketDay(day)) {
            village.record(
                    day,
                    VillageEvent.Kind.NOTE,
                    Text.t(
                            "text.townsfolk.villagemanager.market_day_s_stalls_up_in_the_square.d7c9eb",
                            opened));
            manager.announce(
                    village,
                    Text.t(
                            "text.townsfolk.villagemanager.market_day_the_stalls_are_going_up_round_t.e49044"));
        }

        Calendar.Festival festival = Calendar.festivalOn(day);
        var hours = VillageAgenda.hours(village, VillageAgenda.Slot.FESTIVAL);
        boolean festive =
                festival != null && festival != Calendar.Festival.ALL_SOULS && hours.contains(time);
        for (TownsfolkEntity resident : village.residents()) {
            if (!festive && resident.getCostume() != 0) resident.setCostume(0);
            if (festive
                    && resident.getCostume() == 0
                    && resident.getProfession() != Profession.PRIEST) {
                resident.setCostume(
                        1 + Math.floorMod(resident.getUUID().hashCode() + (int) day, 4));
            }
        }
        if (festive
                && village.decorDay == day
                && festival != Calendar.Festival.EASTER
                && time >= hours.end() - 700
                && this.level.random.nextInt(3) == 0) {
            this.launchFirework(village, festival);
        }
    }

    private @Nullable BlockPos openGround(int count, int quantity, int count2) {
        for (int index = 3; index >= -6; index--) {
            BlockPos position = new BlockPos(count, quantity + index, count2);
            if (!LoadedChunks.contains(this.level, position)) {
                return null;
            }

            if (this.level.getBlockState(position).isAir()
                    && this.level.getBlockState(position.above()).isAir()) {
                BlockPos position2 = position.below();
                BlockState blockState = this.level.getBlockState(position2);
                if (blockState.isFaceSturdy(this.level, position2, Direction.UP)) {
                    return position;
                }
            }
        }

        return null;
    }

    private void launchFirework(Village village, Calendar.Festival festival) {
        BlockPos pos = village.square(this.level);

        if (pos != null) {
            RandomSource random = this.level.getRandom();
            BlockPos position = null;

            for (int index = 0; index < 8 && position == null; index++) {
                double offset = random.nextDouble() * Math.PI * 2.0;
                int amount = 7 + random.nextInt(5);
                BlockPos pos2 =
                        this.openGround(
                                pos.getX() + (int) Math.round(Math.cos(offset) * amount),
                                pos.getY(),
                                pos.getZ() + (int) Math.round(Math.sin(offset) * amount));
                if (pos2 != null && this.level.canSeeSky(pos2)) {
                    position = pos2;
                }
            }

            if (position != null) {
                DyeColor[] dyeColors = palette(festival);
                var explosions = new ArrayList<FireworkExplosion>();
                int amount2 = 1 + random.nextInt(2);
                Shape[] shapes =
                        new Shape[] {Shape.LARGE_BALL, Shape.SMALL_BALL, Shape.STAR, Shape.BURST};

                for (int index2 = 0; index2 < amount2; index2++) {
                    IntArrayList colours = new IntArrayList();
                    colours.add(dyeColors[random.nextInt(dyeColors.length)].getFireworkColor());
                    colours.add(dyeColors[random.nextInt(dyeColors.length)].getFireworkColor());
                    IntArrayList intArrayList2 = new IntArrayList();
                    intArrayList2.add(DyeColor.WHITE.getFireworkColor());
                    explosions.add(
                            new FireworkExplosion(
                                    shapes[random.nextInt(shapes.length)],
                                    colours,
                                    intArrayList2,
                                    random.nextBoolean(),
                                    random.nextBoolean()));
                }

                ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
                stack.set(
                        DataComponents.FIREWORKS, new Fireworks(1 + random.nextInt(2), explosions));
                FireworkRocketEntity fireworkRocketEntity =
                        new FireworkRocketEntity(
                                this.level,
                                position.getX() + 0.5,
                                position.getY() + 0.1,
                                position.getZ() + 0.5,
                                stack);
                this.level.addFreshEntity(fireworkRocketEntity);
            }
        }
    }
}
