package com.eli.townsfolk.entity.ai.household;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.Painting;
import net.minecraft.world.item.BannerItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Lets residents furnish their own homes during available time. */
public final class DecorateHomeGoal extends TownsfolkGoal {
    private static final Item[] MADE =
            new Item[] {
                Items.WHITE_BANNER,
                Items.RED_BANNER,
                Items.BLUE_BANNER,
                Items.YELLOW_BANNER,
                Items.GREEN_BANNER,
                Items.PURPLE_BANNER,
                Items.ORANGE_BANNER,
                Items.LIGHT_BLUE_BANNER
            };
    private @Nullable Building home;
    private @Nullable BlockPos spot;
    private int retry;
    private @Nullable Direction wallFacing;
    private @Nullable Item wallPiece;

    public DecorateHomeGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.folk.isChild()
                || this.folk.isSleeping()
                || this.folk.isHungry()
                || this.folk.isChatting()) {
            return false;
        }

        if (!this.phase().isSocial()) {
            return false;
        }

        long day = com.eli.townsfolk.village.Calendar.day(this.folk.level());
        if (this.folk.getLastDecoratedDay() == day) {
            return false;
        }

        Village village = this.village();
        if (village == null) {
            return false;
        }

        int count = Math.max(100, Math.round(200.0F * this.folk.getPersonality().indulgence));
        if (this.folk.getPurse() < count + 400) {
            this.retry = 1200;
            return false;
        }

        this.home = village.homeOf(this.folk.getUUID());
        BlockPos homeBed = this.folk.getHomeBed();
        if (this.home != null
                && this.home.enclosed
                && homeBed != null
                && this.home.contains(homeBed)) {
            this.spot = this.findWall(village, this.home, homeBed);
            if (this.spot != null) return true;
        }
        this.retry = 2400;
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return this.spot != null && !this.folk.isSleeping() && !this.folk.isHungry();
    }

    @Override
    public void start() {
        this.resetStuck();
        this.folk.setWorkStatus(
                Text.t(
                        "text.townsfolk.decoratehomegoal.taking_something_home_for_the_house.f6cdec"));
        this.walkTo(this.spot, 0.5);
    }

    @Override
    public void tick() {
        if (spot == null) return;
        if (isNear(spot, 3.0) && home != null && home.contains(folk.blockPosition())) {
            folk.getNavigation().stop();
            lookAt(spot);
            Village village = village();
            if (village != null) hangSomething(village);
            spot = null;
        } else if (folk.getNavigation().isDone() || checkStuck(100)) {
            if (!walkTo(spot, 0.5) || stuckTicks > 300) spot = null;
            resetStuck();
        }
    }

    private @Nullable BlockPos findWall(Village village, Building building, BlockPos pos) {
        Item wallPiece = this.wallGoods(village);
        if (wallPiece == null) {
            return null;
        }

        int size = this.level().getEntitiesOfClass(HangingEntity.class, building.aabb()).size();
        if (size >= Math.max(2, Math.min(6, building.floorTiles / 12))) {
            return null;
        }

        ArrayList<BlockPos> list = new ArrayList<>();
        ArrayList<Direction> list2 = new ArrayList<>();

        for (int index = -6; index <= 6; index++) {
            for (int index2 = -6; index2 <= 6; index2++) {
                for (int index3 = 1; index3 <= 2; index3++) {
                    BlockPos position = pos.offset(index, index3, index2);
                    if (building.contains(position)
                            && this.level().getBlockState(position).isAir()
                            && (building.doorPos == null
                                    || !(position.distSqr(building.doorPos) < 6.0))) {
                        for (Direction direction : Plane.HORIZONTAL) {
                            BlockPos position2 = position.relative(direction.getOpposite());
                            if (this.level()
                                    .getBlockState(position2)
                                    .isFaceSturdy(this.level(), position2, direction)) {
                                list.add(position.immutable());
                                list2.add(direction);
                            }
                        }
                    }
                }
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        int roll = this.folk.getRandom().nextInt(list.size());
        this.wallFacing = list2.get(roll);
        this.wallPiece = wallPiece;
        return list.get(roll);
    }

    private @Nullable Item wallGoods(Village village) {
        Item[] items = new Item[] {Items.PAINTING, Items.ITEM_FRAME};
        ArrayList<Item> list = new ArrayList<>();

        for (Item item : items) {
            if (village.countForSale(this.level(), stack -> stack.is(item)) > 0) {
                list.add(item);
            }
        }

        for (Item currentItem : MADE) {
            if (currentItem instanceof BannerItem
                    && village.countForSale(
                                    this.level(), currentStack -> currentStack.is(currentItem))
                            > 0) {
                list.add(currentItem);
            }
        }

        return list.isEmpty() ? null : list.get(this.folk.getRandom().nextInt(list.size()));
    }

    private void hangSomething(Village village) {
        if (this.spot != null && this.wallFacing != null && this.wallPiece != null) {
            if (this.level().getBlockState(this.spot).isAir()) {
                Item wallPiece = this.wallPiece;
                ItemStack stack =
                        this.folk.buyFromStorage(
                                village, currentStack -> currentStack.is(wallPiece), 1, false);
                if (!stack.isEmpty()) {
                    boolean enabled;
                    if (wallPiece == Items.PAINTING) {
                        enabled = this.hangPainting();
                    } else if (wallPiece == Items.ITEM_FRAME) {
                        enabled = this.hangFrame();
                    } else {
                        enabled = this.hangBanner(wallPiece);
                    }

                    if (!enabled) {
                        this.folk.addToInventory(stack);
                    } else {
                        this.folk.setLastDecoratedDay(
                                com.eli.townsfolk.village.Calendar.day(this.folk.level()));
                        this.folk.addDecoration();
                        this.folk.addHappiness(9);
                        this.playSound(SoundEvents.WOOD_PLACE, 0.7F, 1.0F);
                        this.level()
                                .sendParticles(
                                        ParticleTypes.HAPPY_VILLAGER,
                                        this.spot.getX() + 0.5,
                                        this.spot.getY() + 0.5,
                                        this.spot.getZ() + 0.5,
                                        6,
                                        0.3,
                                        0.3,
                                        0.3,
                                        0.0);
                    }
                }
            }
        }
    }

    private boolean hangPainting() {
        var result = Painting.create(this.level(), this.spot, this.wallFacing);
        if (result.isEmpty()) {
            return false;
        }

        Painting painting = result.get();
        this.level().addFreshEntity(painting);
        painting.playPlacementSound();
        return true;
    }

    private boolean hangFrame() {
        ItemFrame itemFrame = new ItemFrame(this.level(), this.spot, this.wallFacing);
        if (!itemFrame.survives()) {
            return false;
        }

        ItemStack stack =
                this.folk.takeFromInventory(
                        currentStack ->
                                currentStack.is(ItemTags.FLOWERS)
                                        || currentStack.is(ItemTags.SAPLINGS),
                        1);
        if (!stack.isEmpty()) {
            itemFrame.setItem(stack);
        }

        this.level().addFreshEntity(itemFrame);
        itemFrame.playPlacementSound();
        return true;
    }

    private boolean hangBanner(Item item) {
        if (item instanceof BannerItem bannerItem) {
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(bannerItem.getBlock());
            ResourceLocation key2 = key.withPath(key.getPath().replace("_banner", "_wall_banner"));
            if (!BuiltInRegistries.BLOCK.containsKey(key2)) {
                return false;
            }

            Block block = BuiltInRegistries.BLOCK.get(key2);
            BlockState state = block.defaultBlockState();
            if (!state.hasProperty(WallBannerBlock.FACING)) {
                return false;
            }

            state = state.setValue(WallBannerBlock.FACING, this.wallFacing);
            return !state.canSurvive(this.level(), this.spot)
                    ? false
                    : this.level().setBlock(this.spot, state, 3);
        } else {
            return false;
        }
    }

    @Override
    public void stop() {
        folk.getNavigation().stop();
        folk.setWorkStatus(Component.empty());
        home = null;
        spot = null;
        wallPiece = null;
        wallFacing = null;
        retry = 1200;
    }
}
