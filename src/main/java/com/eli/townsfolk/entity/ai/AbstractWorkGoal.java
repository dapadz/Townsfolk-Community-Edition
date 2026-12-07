package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Common movement and shift checks for goals that work at an assigned site. */
public abstract class AbstractWorkGoal extends TownsfolkGoal {
    protected final Profession profession;
    protected AbstractWorkGoal.Phase phase = AbstractWorkGoal.Phase.IDLE;
    protected @Nullable BlockPos target;
    protected @Nullable Building workplace;
    protected int actionTimer;
    protected int retry;
    protected int waitTimer;
    protected boolean finished;
    protected int depositThreshold = 12;
    private final Map<Long, Long> blacklist = new HashMap<>();
    private int scanCooldown;
    private boolean waitedForWork;
    private @Nullable BlockPos standCacheFor;
    private @Nullable BlockPos standCache;
    private int standCacheAt = Integer.MIN_VALUE;

    // Goal.setFlags only copies controls into its internal set. Use the base implementation
    // directly.
    @SuppressWarnings("this-escape")
    protected AbstractWorkGoal(TownsfolkEntity resident, Profession profession) {
        super(resident);
        this.profession = profession;
        super.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    protected abstract @Nullable BlockPos findTarget();

    protected abstract int duration();

    protected abstract void performAction(BlockPos pos);

    protected double reach() {
        return 2.4;
    }

    protected boolean withinReach(BlockPos pos) {
        return !this.isNear(pos, this.reach())
                        || !com.eli.townsfolk.entity.ai.nav.NavigationTargets.canInteract(
                                this.folk, pos)
                ? false
                : this.workplace == null
                        || !this.workplace.enclosed
                        || !this.workplace.contains(pos)
                        || this.workplace.contains(this.folk.blockPosition())
                        || this.insideStand(pos) == null;
    }

    protected @Nullable BlockPos insideStand(BlockPos pos) {
        if (this.workplace == null) {
            return null;
        }

        if (this.standCacheFor != null
                && this.standCacheFor.equals(pos)
                && this.folk.tickCount - this.standCacheAt < 200) {
            return this.standCache;
        }

        this.standCacheFor = pos.immutable();
        this.standCacheAt = this.folk.tickCount;
        this.standCache = null;
        BlockPos standCache = null;
        double bestDistance = Double.MAX_VALUE;

        for (int index = -2; index <= 2; index++) {
            for (int index2 = -2; index2 <= 2; index2++) {
                for (int index3 = -1; index3 <= 1; index3++) {
                    if (index != 0 || index2 != 0) {
                        BlockPos position = pos.offset(index, index3, index2);
                        if (this.workplace.contains(position) && this.standableAt(position, pos)) {
                            double distanceSquared = position.distSqr(pos);
                            if (distanceSquared < bestDistance) {
                                bestDistance = distanceSquared;
                                standCache = position.immutable();
                            }
                        }
                    }
                }
            }
        }

        this.standCache = standCache;
        return standCache;
    }

    private boolean standableAt(BlockPos pos, BlockPos position) {
        if (!Double.isFinite(
                com.eli.townsfolk.entity.ai.nav.Passages.floor(
                        this.level(), pos, this.folk.getBbWidth(), this.folk.getBbHeight())))
            return false;

        double offset = pos.getX() + 0.5 - (position.getX() + 0.5);
        double offset2 = pos.getY() - (position.getY() + 0.5);
        double offset3 = pos.getZ() + 0.5 - (position.getZ() + 0.5);
        double offset4 = this.reach() - 0.35;
        return offset * offset + offset2 * offset2 + offset3 * offset3 <= offset4 * offset4;
    }

    protected BlockPos walkTarget(BlockPos pos) {
        if (this.workplace != null && this.workplace.enclosed && this.workplace.contains(pos)) {
            BlockPos position = this.insideStand(pos);
            if (position != null) {
                return position;
            }
        }

        return pos;
    }

    protected boolean requiresWorkplace() {
        return this.profession.workplace != null;
    }

    protected boolean depositWhenIdle() {
        return true;
    }

    protected boolean needDeposit() {
        return this.folk.inventoryCount() >= this.depositThreshold || this.folk.inventoryFull();
    }

    protected ToolKind requiredTool() {
        return ToolKind.NONE;
    }

    protected boolean hasRequiredTool() {
        return this.requiredTool() == ToolKind.NONE
                || this.folk.hasTool() && this.requiredTool().matches(this.folk.getTool());
    }

    protected ItemStack heldTool() {
        return this.requiredTool() != ToolKind.NONE && this.folk.hasTool()
                ? this.folk.getTool()
                : ItemStack.EMPTY;
    }

    @Override
    protected int scaled(int count) {
        int quantity = super.scaled(count);
        return this.hasRequiredTool() ? quantity : Math.round(quantity * 2.8F);
    }

    protected int xpPerAction() {
        return 6;
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        if (this.phase() != Schedule.Activity.WORK
                || this.folk.isChild()
                || this.folk.isSleeping()
                || this.folk.getHunger() < 12) {
            return false;
        }

        if (this.folk.isChatting()) {
            return false;
        }

        if (Events.excusedFromWork(this.folk)) {
            this.retry = 40;
            return false;
        }

        Village village = this.village();
        if (village == null) {
            this.retry = 200;
            return false;
        }

        if (this.requiresWorkplace()) {
            this.workplace =
                    com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
            if (this.workplace == null) {
                if (this.folk.workState == com.eli.townsfolk.village.work.WorkState.NO_WORKPLACE)
                    this.folk.think(Thought.NO_WORKPLACE, 200);
                this.retry =
                        this.folk.workState == WorkState.SEARCH
                                ? 1 + Math.floorMod(this.folk.getId(), 6)
                                : 60;
                return false;
            }
        }

        if (this.workplace != null
                && !com.eli.townsfolk.village.building.BuildingScanner.contentsLoaded(
                        this.level(), this.workplace)) {
            this.retry = 200;
            this.folk.setWorkStatus(Text.t("village.upgrade.unloaded_work"));
            return false;
        }
        this.finished = false;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return !this.finished
                && (this.workplace == null
                        || com.eli.townsfolk.village.building.BuildingScanner.contentsLoaded(
                                this.level(), this.workplace))
                && this.phase() == Schedule.Activity.WORK
                && !this.folk.isSleeping()
                && this.folk.getHunger() >= 8
                && this.folk.getVillage() != null
                && !this.folk.isChatting()
                && (this.folk.tickCount % 20 != 0 || !Events.excusedFromWork(this.folk));
    }

    @Override
    public void start() {
        this.phase = AbstractWorkGoal.Phase.IDLE;
        this.target = null;
        this.scanCooldown = 0;
        this.waitedForWork = false;
        this.standCacheFor = null;
        this.resetStuck();
        this.folk.setWorkStatus(Component.empty());
        this.folk.setItemInHand(InteractionHand.MAIN_HAND, this.heldTool());
    }

    protected boolean handItemIsPermanent() {
        return false;
    }

    @Override
    public void stop() {
        if (this.profession == Profession.FARMER && this.village() != null)
            this.village().farms.release(this.folk.getUUID());
        this.folk.setWorking(false);
        this.folk.getNavigation().stop();
        this.nav().stop();
        if (!this.handItemIsPermanent()
                && (this.requiredTool() == ToolKind.NONE || !this.folk.hasTool())) {
            this.folk.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }

        this.phase = AbstractWorkGoal.Phase.IDLE;
        this.target = null;
        this.retry = 40;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (this.profession == Profession.FARMER
                && this.village() != null
                && this.target != null
                && (this.phase == Phase.WALK || this.phase == Phase.ACT)) {
            if (!this.village()
                    .farms
                    .claim(this.target, this.folk.getUUID(), this.level().getGameTime())) {
                this.target = null;
                this.phase = Phase.IDLE;
                return;
            }
        }
        switch (this.phase) {
            case IDLE:
                this.tickIdle();
                break;
            case WALK:
                this.tickWalk();
                break;
            case ACT:
                this.tickAct();
                break;
            case DEPOSIT:
                this.tickDeposit();
                break;
            case WAIT:
                this.tickWait();
        }
    }

    private void tickIdle() {
        if (this.requiresWorkplace()
                && this.folk.consumeAssignmentChange()
                && this.village() != null) {
            this.workplace =
                    com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
            if (this.workplace == null) {
                this.finished = true;
                return;
            }
        }
        this.folk.setWorking(false);
        // A retry delay means there has been no new scan. Keep the actual failure
        // visible and do not enter a long no-work wait on the basis of an empty cache.
        if (this.scanCooldown-- > 0) return;
        this.scanCooldown = 6;
        BlockPos target = this.findTargetSafe();
        if (target == null && !this.stillSearching() && this.requiresWorkplace())
            target = this.tryOtherWorkplaces();

        if (target == null && this.stillSearching() && !this.needDeposit()) {
            this.folk.setWorkStatus(this.searchingReason());
        } else {
            if (this.needDeposit()
                    || this.depositWhenIdle() && this.folk.inventoryCount() > 0 && target == null) {
                Village village = this.village();
                BlockPos destination = village != null ? this.depositPoint(village) : null;
                if (destination != null) {
                    this.releasePlot();
                    this.target = destination;
                    this.phase = Phase.DEPOSIT;
                    this.startTrip();
                    this.tickDeposit();
                    return;
                }

                if (this.folk.inventoryFull()) {
                    this.folk.setWorkStatus(Text.t("village.economy.stock_full"));
                    this.finished = true;
                    this.retry = 200;
                    return;
                }
            }

            if (target == null) {
                this.folk.setWorkStatus(this.idleReason());
                if (this.waitedForWork) {
                    this.finished = true;
                    return;
                }
                this.folk.think(Thought.NO_WORK, 160);
                if (this.workplace != null
                        && !this.workplace.contains(this.folk.blockPosition())
                        && !this.isNear(this.workplace.insidePos(), 6.0)) {
                    this.walkInto(this.workplace, 0.55);
                }

                this.waitTimer = 100 + this.folk.getRandom().nextInt(100);
                this.phase = AbstractWorkGoal.Phase.WAIT;
            } else {
                this.waitedForWork = false;
                if (this.hasRequiredTool()) {
                    this.folk.setWorkStatus(Component.empty());
                    this.folk.clearThought(Thought.NEEDS_TOOL);
                } else {
                    this.folk.setWorkStatus(
                            Text.t(
                                    "text.townsfolk.abstractworkgoal.working_without_a_s.cf2687",
                                    this.requiredTool().displayName));
                    this.folk.think(Thought.NEEDS_TOOL, 160);
                }

                this.scanCooldown = 0;
                this.target = target;
                this.phase = Phase.WALK;
                this.startTrip();
                this.beginWalk();
            }
        }
    }

    private void releasePlot() {
        if (this.profession == Profession.FARMER && this.village() != null)
            this.village().farms.release(this.folk.getUUID());
    }

    private void retryOtherTarget() {
        this.releasePlot();
        this.shelve(this.target);
        this.nav().stop();
        this.target = null;
        this.folk.setWorkStatus(Text.t("village.upgrade.blocked"));
        this.scanCooldown = 4 + Math.floorMod(this.folk.getId(), 8);
        this.phase = Phase.IDLE;
    }

    private void beginWalk() {
        if (!this.continueTrip(this::walkToAction)) this.retryOtherTarget();
    }

    private boolean walkToAction() {
        if (this.target == null) return false;
        if (this.withinReach(this.target)) return true;
        if (this.requiresExactApproach(this.target)) {
            Building room =
                    this.profession == Profession.FARMER ? null : this.targetBuilding(this.target);
            return this.approachForTrip(this.target, room, this.reach(), 0.62);
        }
        return this.walkTo(this.walkTarget(this.target), 0.62);
    }

    protected boolean requiresExactApproach(BlockPos target) {
        return this.workplace != null
                && this.workplace.enclosed
                && this.workplace.ownsPointsAt(target);
    }

    private void tickWalk() {
        if (this.target == null) {
            this.phase = Phase.IDLE;
        } else if (this.withinReach(this.target)) {
            this.nav().stop();
            if (this.folk.workState == WorkState.SEARCH) this.folk.setWorkStatus(Component.empty());
            this.phase = Phase.ACT;
            this.actionTimer = this.scaled(this.duration());
            this.lookAt(this.target);
        } else {
            this.beginWalk();
        }
    }

    private void tickAct() {
        if (this.target == null) {
            this.phase = AbstractWorkGoal.Phase.IDLE;
        } else if (this.requiresExactApproach(this.target) && !this.withinReach(this.target)) {
            this.folk.setWorking(false);
            this.phase = Phase.WALK;
            this.startTrip();
        } else {
            this.folk.setWorking(true);
            this.lookAt(this.target);
            if (this.actionTimer % 6 == 0) {
                this.swing();
            }

            if (--this.actionTimer <= 0) {
                if (this.requiredTool() != ToolKind.NONE && this.folk.hasTool()) {
                    this.folk.damageTool();
                }

                this.performAction(this.target);
                if (this.profession == Profession.FARMER && this.village() != null)
                    this.village().farms.release(this.folk.getUUID());
                this.folk.addXp(this.xpPerAction());
                this.folk.setWorking(false);
                this.target = null;
                this.phase = AbstractWorkGoal.Phase.IDLE;
            }
        }
    }

    private void tickDeposit() {
        if (this.target == null) {
            this.phase = Phase.IDLE;
            return;
        }
        if (com.eli.townsfolk.entity.ai.nav.NavigationTargets.atInteraction(
                this.folk, this.target, null, 2.8)) {
            this.nav().stop();
            this.lookAt(this.target);
            this.swing();
            if (this.workplace != null) this.folk.stockShop(this.workplace);
            this.target = null;
            this.phase = Phase.IDLE;
            if (this.folk.inventoryFull()) {
                this.finished = true;
                this.retry = 400;
            }
            return;
        }
        if (!this.continueTrip(() -> this.approachForTrip(this.target, null, 2.8, .62))) {
            com.eli.townsfolk.village.logistics.StorageAccess.blocked(this.folk, this.target);
            this.target = null;
            this.phase = Phase.IDLE;
            this.scanCooldown = 5;
        }
    }

    private void tickWait() {
        if (--this.waitTimer <= 0) {
            // The next IDLE tick owns the scan and any reservation it creates.
            this.waitedForWork = true;
            this.scanCooldown = 0;
            this.phase = Phase.IDLE;
        }
    }

    private @Nullable BlockPos depositPoint(Village village) {
        if (this.workplace == null || !this.folk.hasStockFor(this.workplace)) return null;
        return Shops.stockPoint(this.level(), this.workplace, this.folk);
    }

    protected Component idleReason() {
        return Text.t("text.townsfolk.abstractworkgoal.nothing_to_do_right_now.84bf56");
    }

    protected boolean stillSearching() {
        return false;
    }

    protected Component searchingReason() {
        return Text.t("text.townsfolk.abstractworkgoal.looking_for_work.9f15b8");
    }

    protected boolean rotatesWorkplaces() {
        return false;
    }

    private @Nullable BlockPos tryOtherWorkplaces() {
        if (this.profession.workplace != null && this.village() != null) {
            if (this.village().farms.fixed(this.folk.getUUID())) return null;
            Building previous = this.workplace;
            this.workplace =
                    this.village()
                            .farms
                            .select(
                                    this.village(),
                                    this.folk,
                                    previous == null ? null : previous.framePos.asLong());
            if (this.workplace == null) {
                this.workplace = previous;
                return null;
            }
            return this.findTargetSafe();
        }
        if (this.rotatesWorkplaces() && this.workplace != null) {
            Village village = this.village();
            if (village == null) {
                return null;
            }

            var buildings = village.workplaces(this.profession);
            if (buildings.size() <= 1) {
                return null;
            }

            BlockPos position = this.folk.blockPosition();
            ArrayList<Building> buildings2 = new ArrayList<>(buildings);
            buildings2.sort(
                    Comparator.comparingDouble(building -> building.center().distSqr(position)));
            Building workplace = this.workplace;

            for (Building workplace2 : buildings2) {
                if (workplace2 != workplace) {
                    this.workplace = workplace2;
                    BlockPos pos = this.findTargetSafe();
                    if (pos != null) {
                        return pos;
                    }
                }
            }

            this.workplace = workplace;
            return null;
        } else {
            return null;
        }
    }

    private @Nullable BlockPos findTargetSafe() {
        try {
            BlockPos found = this.findTarget();
            if (found != null
                    && this.profession == Profession.FARMER
                    && this.village() != null
                    && !this.village()
                            .farms
                            .claim(found, this.folk.getUUID(), this.level().getGameTime())) {
                this.shelve(found);
                return null;
            }
            return found;
        } catch (Exception exception) {
            Townsfolk.LOGGER.warn(
                    "Work goal error for {}: {}", this.profession, exception.toString());
            return null;
        }
    }

    protected void blacklist(BlockPos pos) {
        this.blacklist.put(pos.asLong(), this.folk.level().getGameTime() + 1200L);
    }

    protected void shelve(BlockPos pos) {
        this.blacklist.put(pos.asLong(), this.folk.level().getGameTime() + 100L);
    }

    protected boolean isBlacklisted(BlockPos pos) {
        Long value = this.blacklist.get(pos.asLong());
        if (value == null) {
            return false;
        } else if (this.folk.level().getGameTime() > value) {
            this.blacklist.remove(pos.asLong());
            return false;
        } else {
            return true;
        }
    }

    protected void collect(List<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            if (!stack.isEmpty()) {
                ModComponents.mark(stack);
                ItemStack currentStack = this.folk.addToInventory(stack);
                if (!currentStack.isEmpty()) {
                    this.folk.spawnAtLocation(currentStack);
                }
            }
        }
    }

    protected void collect(ItemStack stack) {
        this.collect(List.of(stack));
    }

    protected int bonus(Stat stat) {
        if (!this.hasRequiredTool()) {
            return 0;
        }

        int total = 0;
        if (this.folk.getRandom().nextFloat() < this.folk.bonusChance(stat)) {
            total++;
        }

        if (this.folk.getRandom().nextFloat() < this.folk.bonusChance(stat) * 0.4F) {
            total++;
        }

        return total;
    }

    protected boolean insideWorkplace(BlockPos pos) {
        return this.workplace != null && this.workplace.contains(pos);
    }

    protected Village requireVillage() {
        Village village = this.village();
        if (village == null) {
            throw new IllegalStateException("no village");
        } else {
            return village;
        }
    }

    protected AbstractWorkGoal.BlockType blockTypeAt(BlockPos pos) {
        return new AbstractWorkGoal.BlockType(this.state(pos));
    }

    public BuildingType workplaceType() {
        return this.profession.workplace;
    }

    public record BlockType(BlockState state) {}

    protected enum Phase {
        IDLE,
        WALK,
        ACT,
        DEPOSIT,
        WAIT;
    }
}
