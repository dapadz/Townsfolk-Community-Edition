package com.eli.townsfolk.entity.ai.work;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.production.Mineshaft;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Coordinates mining work and the items recovered during the shift. */
public class MinerWorkGoal extends AbstractWorkGoal {
    private static final int DARK = 7;
    private MinerWorkGoal.Job job = MinerWorkGoal.Job.DIG;
    private long shaft;
    private boolean holding;
    private @Nullable BlockPos standSpot;
    private Component idleNote = Text.t("text.townsfolk.minerworkgoal.no_shaft_to_work.c36953");
    private int torchScan;
    private int supplyScan;

    public MinerWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.MINER);
        this.depositThreshold = 24;
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.PICKAXE;
    }

    @Override
    protected Component idleReason() {
        return this.idleNote;
    }

    @Override
    protected boolean rotatesWorkplaces() {
        return true;
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        if (this.workplace == null) {
            return null;
        }

        Village village = this.requireVillage();
        long gameTime = this.level().getGameTime();
        long key = Mineshaft.key(this.workplace);
        if (village.shaftHeldByOther(key, this.folk.getUUID(), gameTime)) {
            this.idleNote =
                    Text.t(
                            "text.townsfolk.minerworkgoal.another_miner_is_working_this_shaft.52256f");
            return null;
        }

        Direction direction = Mineshaft.heading(this.workplace);
        BlockPos doorPos = this.workplace.doorPos;
        Mineshaft.Face face = Mineshaft.face(this.level(), village, this.workplace);
        int count = face.depth();
        BlockPos next = doorPos.relative(direction, Math.min(32, count + 1));
        if (!LoadedChunks.contains(this.level(), next)) {
            this.idleNote = Text.t("village.upgrade.unloaded_work");
            return null;
        }
        if (face.blocked()
                && (Mineshaft.nearFluid(this.level(), next)
                        || Mineshaft.nearFluid(this.level(), next.above()))) {
            this.idleNote = Text.t("village.upgrade.mine_fluid");
            return null;
        }
        BlockPos pos = face.block();
        boolean enabled = face.blocked();
        if (pos != null && this.isBlacklisted(pos)) {
            pos = null;
        }

        BlockPos position = this.findWallOre(doorPos, direction, count);
        if (position != null) {
            this.job = MinerWorkGoal.Job.ORE;
            this.standSpot = this.standFor(position, doorPos, direction, count);
            return this.take(village, key, position);
        }

        if (--this.torchScan <= 0) {
            this.torchScan = 20;
            BlockPos standSpot = this.findDarkSpot(doorPos, direction, count);
            if (standSpot != null) {
                if (this.fetchTorches(village)) {
                    this.folk.clearThought(Thought.NEEDS_TORCHES);
                    this.job = MinerWorkGoal.Job.TORCH;
                    this.standSpot = standSpot;
                    return this.take(village, key, standSpot);
                }

                this.folk.think(Thought.NEEDS_TORCHES, 200);
            }
        }

        if (pos != null) {
            this.job = MinerWorkGoal.Job.DIG;
            this.standSpot = count <= 0 ? doorPos : doorPos.relative(direction, count);
            return this.take(village, key, pos);
        } else {
            this.idleNote =
                    count >= 32
                            ? Text.t(
                                    "text.townsfolk.minerworkgoal.the_shaft_is_worked_out_it_needs_blessing.259658")
                            : (enabled
                                    ? Text.t(
                                            "text.townsfolk.minerworkgoal.the_shaft_has_struck_something_no_pickaxe.3c58bd")
                                    : Text.t(
                                            "text.townsfolk.minerworkgoal.the_shaft_has_come_out_into_the_open.7391d8"));
            return null;
        }
    }

    private @Nullable BlockPos take(Village village, long shaft, BlockPos pos) {
        if (!village.claimShaft(shaft, this.folk.getUUID(), this.level().getGameTime())) {
            this.idleNote =
                    Text.t(
                            "text.townsfolk.minerworkgoal.another_miner_is_working_this_shaft.52256f");
            return null;
        }

        if (this.holding && this.shaft != shaft) {
            village.releaseShaft(this.shaft, this.folk.getUUID());
        }

        this.shaft = shaft;
        this.holding = true;
        return pos;
    }

    @Override
    public void tick() {
        if (this.holding && this.folk.tickCount % 40 == 0) {
            Village village = this.village();
            if (village != null
                    && !village.claimShaft(
                            this.shaft, this.folk.getUUID(), this.level().getGameTime())) {
                this.holding = false;
            }
        }

        super.tick();
    }

    private BlockPos standFor(BlockPos pos, BlockPos position, Direction direction, int count) {
        int quantity = Math.max(1, Math.min(count, alongAxis(pos, position, direction)));
        return count <= 0 ? position : position.relative(direction, quantity);
    }

    private static int alongAxis(BlockPos pos, BlockPos position, Direction direction) {
        return (pos.getX() - position.getX()) * direction.getStepX()
                + (pos.getZ() - position.getZ()) * direction.getStepZ();
    }

    private @Nullable BlockPos findWallOre(BlockPos pos, Direction direction, int count) {
        if (count <= 0) {
            return null;
        }

        Direction counterClockWise = direction.getCounterClockWise();
        Direction clockWise = direction.getClockWise();
        BlockPos position = null;
        double bestDistance = Double.MAX_VALUE;

        for (int index = 1; index <= count; index++) {
            BlockPos position2 = pos.relative(direction, index);
            BlockPos position3 = position2.above();

            for (BlockPos pos2 :
                    new BlockPos[] {
                        position2.relative(counterClockWise),
                        position2.relative(clockWise),
                        position3.relative(counterClockWise),
                        position3.relative(clockWise)
                    }) {
                if (this.level().isLoaded(pos2)
                        && Mineshaft.isOre(this.state(pos2))
                        && this.diggable(pos2)) {
                    double distanceSquared = pos2.distSqr(this.folk.blockPosition());
                    if (distanceSquared < bestDistance) {
                        bestDistance = distanceSquared;
                        position = pos2.immutable();
                    }
                }
            }
        }

        return position;
    }

    private @Nullable BlockPos findDarkSpot(BlockPos pos, Direction direction, int count) {
        for (int index = 1; index <= count; index++) {
            BlockPos position = pos.relative(direction, index);
            if (this.level().isLoaded(position)
                    && this.state(position).isAir()
                    && this.level().getMaxLocalRawBrightness(position) <= 7) {
                BlockPos position2 = position.below();
                if (this.state(position2).isFaceSturdy(this.level(), position2, Direction.UP)
                        && !this.isBlacklisted(position)
                        && !this.inSomeoneElsesBuilding(position)) {
                    return position.immutable();
                }
            }
        }

        return null;
    }

    private boolean fetchTorches(Village village) {
        if (this.folk.inventoryHas(stack -> stack.is(Items.TORCH))) {
            return true;
        }

        if (--this.supplyScan > 0) {
            return false;
        }

        this.supplyScan = 40;
        ItemStack currentStack =
                this.folk.buyFromStorage(village, stack2 -> stack2.is(Items.TORCH), 16, false);
        if (!currentStack.isEmpty()) {
            this.keep(currentStack);
            return true;
        }

        boolean enabled =
                this.folk.inventoryHas(
                        stack3 -> stack3.is(Items.COAL) || stack3.is(Items.CHARCOAL));
        if (!enabled) {
            return false;
        }

        if (!this.folk.inventoryHas(stack4 -> stack4.is(Items.STICK))) {
            ItemStack stack5 =
                    this.folk.buyFromStorage(village, stack6 -> stack6.is(Items.STICK), 8, false);
            if (stack5.isEmpty()) {
                return false;
            }

            this.keep(stack5);
        }

        ItemStack stack7 =
                this.folk.takeFromInventory(
                        stack8 -> stack8.is(Items.COAL) || stack8.is(Items.CHARCOAL), 1);
        if (stack7.isEmpty()) {
            return false;
        } else {
            ItemStack stack9 = this.folk.takeFromInventory(stack10 -> stack10.is(Items.STICK), 1);
            if (stack9.isEmpty()) {
                this.keep(stack7);
                return false;
            } else {
                this.keep(new ItemStack(Items.TORCH, 4));
                return true;
            }
        }
    }

    private void keep(ItemStack stack) {
        ItemStack currentStack = this.folk.addToInventory(stack);
        if (!currentStack.isEmpty()) {
            this.folk.spawnAtLocation(currentStack);
        }
    }

    private boolean diggable(BlockPos pos) {
        return this.workplace != null && !this.isBlacklisted(pos)
                ? Mineshaft.workable(this.level(), this.village(), this.workplace, pos)
                : false;
    }

    private boolean inSomeoneElsesBuilding(BlockPos pos) {
        return this.workplace != null
                && Mineshaft.inAnotherBuilding(this.village(), this.workplace, pos);
    }

    @Override
    protected void blacklist(BlockPos pos) {
        this.shelve(pos);
    }

    @Override
    protected double reach() {
        return 3.0;
    }

    @Override
    protected boolean withinReach(BlockPos pos) {
        return this.isNear(pos, this.reach());
    }

    @Override
    protected BlockPos walkTarget(BlockPos pos) {
        if (this.standSpot == null) {
            return super.walkTarget(pos);
        } else {
            return this.workplace != null
                            && !this.folk.blockPosition().closerThan(this.workplace.doorPos, 6.0)
                            && this.folk.distanceToSqr(
                                            this.standSpot.getX() + 0.5,
                                            this.standSpot.getY(),
                                            this.standSpot.getZ() + 0.5)
                                    > 784.0
                    ? this.workplace.doorPos
                    : this.standSpot;
        }
    }

    @Override
    protected int duration() {
        return switch (this.job) {
            case DIG -> 26;
            case ORE -> 40;
            case TORCH -> 12;
        };
    }

    @Override
    protected int xpPerAction() {
        return switch (this.job) {
            case DIG -> 3;
            case ORE -> 9;
            case TORCH -> 1;
        };
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (this.job == MinerWorkGoal.Job.TORCH) {
            this.placeTorch(pos);
        } else {
            BlockState state = this.state(pos);
            if (!state.isAir() && this.diggable(pos)) {
                RandomSource random = this.folk.getRandom();
                boolean isOre = Mineshaft.isOre(state);
                ItemStack stack =
                        this.hasRequiredTool()
                                ? this.heldTool()
                                : new ItemStack(Items.WOODEN_PICKAXE);
                var drops =
                        Block.getDrops(
                                state,
                                this.level(),
                                pos,
                                this.level().getBlockEntity(pos),
                                this.folk,
                                stack);
                this.level().destroyBlock(pos, false, this.folk);
                Village village = this.village();
                if (village != null && this.workplace != null) {
                    village.noteDug(Mineshaft.key(this.workplace), pos);
                }

                for (ItemStack currentStack : drops) {
                    this.collect(currentStack);
                }

                if (!drops.isEmpty() && this.hasRequiredTool()) {
                    int count = this.bonus(isOre ? Stat.LUCK : Stat.STRENGTH);
                    if (count > 0) {
                        ItemStack stack2 = (drops.get(0)).copy();
                        stack2.setCount(count);
                        this.collect(stack2);
                    }
                }

                if (!isOre && random.nextFloat() < 0.04F) {
                    this.collect(new ItemStack(Items.FLINT, 1));
                }

                this.playSound(
                        isOre ? SoundEvents.STONE_BREAK : SoundEvents.STONE_HIT,
                        0.9F,
                        isOre ? 1.1F : 0.9F);
                this.folk.setWorkStatus(
                        isOre
                                ? Text.t(
                                        "text.townsfolk.minerworkgoal.working_a_seam_in_the_shaft.3cf054")
                                : Text.t(
                                        "text.townsfolk.minerworkgoal.driving_the_shaft_on.e3332e"));
            } else {
                this.shelve(pos);
            }
        }
    }

    private void placeTorch(BlockPos pos) {
        ItemStack stack =
                this.folk.takeFromInventory(currentStack -> currentStack.is(Items.TORCH), 1);
        if (stack.isEmpty()) {
            this.blacklist(pos);
        } else {
            BlockState state = Blocks.TORCH.defaultBlockState();
            if (this.state(pos).isAir() && state.canSurvive(this.level(), pos)) {
                this.level().setBlockAndUpdate(pos, state);
                Village village = this.village();
                if (village != null && this.workplace != null) {
                    village.noteDug(Mineshaft.key(this.workplace), pos);
                }

                this.level()
                        .playSound(
                                (Player) null,
                                pos,
                                SoundEvents.WOOD_PLACE,
                                SoundSource.BLOCKS,
                                0.6F,
                                1.0F);
                this.folk.setWorkStatus(
                        Text.t("text.townsfolk.minerworkgoal.lighting_the_shaft.06411e"));
            } else {
                this.keep(stack);
                this.blacklist(pos);
            }
        }
    }

    @Override
    public void stop() {
        Village village = this.village();
        if (village != null && this.holding) {
            village.releaseShaft(this.shaft, this.folk.getUUID());
        }

        this.holding = false;
        this.standSpot = null;
        super.stop();
    }

    private enum Job {
        DIG,
        ORE,
        TORCH;
    }
}
