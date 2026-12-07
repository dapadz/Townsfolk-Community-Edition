package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageArrivals;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.Pastime;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

/** Runs an optional leisure activity while a resident has free time. */
public final class PastimeGoal extends TownsfolkGoal {
    private static final int SHORTEST = 600;
    private static final int LONGEST = 1400;
    private Pastime.@Nullable Scene scene;
    private @Nullable BlockPos where;
    private @Nullable BlockPos grave;
    private @Nullable BlockPos seat;
    private @Nullable TownsfolkEntity along;
    private boolean host;
    private int ticks;
    private int retry;
    private int walkTries;
    private boolean propInHand;
    private @Nullable ItemStack realTool;

    public PastimeGoal(TownsfolkEntity resident) {
        super(resident);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        this.retry = 60;
        if (this.folk.isSleeping()
                || this.folk.isChatting()
                || this.folk.isHungry()
                || this.folk.isJailed()
                || this.folk.isUnderArrest()
                || this.folk.getTradingPlayer() != null) {
            return false;
        }

        if (!this.phase().isSocial()) {
            return false;
        }

        if (Events.current(this.folk) != null) {
            return false;
        }

        Village village = this.village();
        if (village != null && this.folk.isResident()) {
            long gameTime = this.level().getGameTime();
            Pastime current = Pastime.current(village, gameTime);
            if (current != null) {
                if (!current.hasRoom() || current.host.equals(this.folk.getUUID())) {
                    return false;
                }

                if (!this.suits(village, current.scene, false)) {
                    return false;
                }
                if (current.scene == Pastime.Scene.GRAVE_VISIT
                        && !current.where.equals(village.parish.address(folk, false))) return false;

                if (this.folk.blockPosition().distSqr(current.where) > 2304.0) {
                    return false;
                }

                this.scene = current.scene;
                this.where = current.where;
                this.host = false;
                return true;
            } else {
                if (this.folk.getRandom().nextFloat() > 0.08F) {
                    this.retry = 200;
                    return false;
                }

                ArrayList<Pastime.Scene> list = new ArrayList<>();

                for (Pastime.Scene scene : Pastime.Scene.values()) {
                    if (this.suits(village, scene, true)) {
                        list.add(scene);
                    }
                }

                if (list.isEmpty()) {
                    this.retry = 400;
                    return false;
                } else {
                    Pastime.Scene scene2 = list.get(this.folk.getRandom().nextInt(list.size()));
                    BlockPos where = this.placeFor(village, scene2);
                    if (where == null) {
                        this.retry = 400;
                        return false;
                    } else {
                        this.scene = scene2;
                        this.where = where;
                        this.host = true;
                        village.pastime =
                                new Pastime(
                                        scene2,
                                        where,
                                        this.folk.getUUID(),
                                        gameTime + 600L + this.folk.getRandom().nextInt(800));
                        return true;
                    }
                }
            }
        } else {
            return false;
        }
    }

    private boolean suits(Village village, Pastime.Scene scene, boolean enabled) {
        return switch (scene) {
            case BENCH_CHAT -> !this.folk.isChild() || !enabled;
            case SQUARE_GAME -> true;
            case FISHING_TRIP ->
                    enabled
                            ? !this.folk.isChild()
                                    && !this.folk.getChildren().isEmpty()
                                    && (village.has(BuildingType.DOCK)
                                            || village.buildings.values().stream()
                                                    .anyMatch(
                                                            b ->
                                                                    com.eli.townsfolk.village
                                                                            .farming.Husbandry
                                                                            .livestock(b.type)))
                            : this.folk.isChild();
            case MARKET_WALK -> true;
            case WATCH_DRILL ->
                    enabled
                            ? this.folk.getProfession() == Profession.GUARD && !this.folk.isChild()
                            : this.folk.getProfession() != Profession.GUARD;
            case GRAVE_VISIT ->
                    village.has(BuildingType.GRAVEYARD)
                            && !this.folk.isChild()
                            && village.parish.address(folk, false) != null;
            case COUNTRY_WALK -> !this.folk.isChild();
            case BARD_CROWD ->
                    enabled
                            ? this.folk.getProfession() == Profession.BARD && !this.folk.isChild()
                            : true;
        };
    }

    private @Nullable BlockPos placeFor(Village village, Pastime.Scene scene) {
        return switch (scene) {
            case BENCH_CHAT -> {
                BlockPos pos = SitGoal.freeChairNearby(this.folk, 12);
                yield pos != null ? pos : this.square(village);
            }
            case SQUARE_GAME, MARKET_WALK -> this.square(village);
            case FISHING_TRIP -> this.water(village);
            case WATCH_DRILL -> {
                Building nearest =
                        village.nearest(BuildingType.BARRACKS, this.folk.blockPosition());
                if (nearest == null) {
                    nearest = village.nearest(BuildingType.GUARD_POST, this.folk.blockPosition());
                }

                if (nearest == null) {
                    nearest = village.nearest(BuildingType.ARMOURY, this.folk.blockPosition());
                }

                yield nearest != null ? nearest.outsidePos() : this.square(village);
            }
            case GRAVE_VISIT -> village.parish.address(folk, false);
            case COUNTRY_WALK -> this.outOfTown(village);
            case BARD_CROWD -> this.square(village);
        };
    }

    private BlockPos square(Village village) {
        return village.gatheringPoint(this.level(), Calendar.Gathering.BELL);
    }

    private @Nullable BlockPos water(Village village) {
        Building nearest = village.nearest(BuildingType.DOCK, this.folk.blockPosition());
        BlockPos pos = nearest != null ? nearest.center() : village.center();

        for (byte value = 2; value <= 24; value += 2) {
            for (int index = 0; index < 24; index++) {
                double offset = this.folk.getRandom().nextDouble() * Math.PI * 2.0;
                BlockPos position =
                        pos.offset(
                                (int) (Math.cos(offset) * value),
                                0,
                                (int) (Math.sin(offset) * value));
                if (!LoadedChunks.contains(this.level(), position)) continue;
                BlockPos heightmapPos = this.level().getHeightmapPos(Types.WORLD_SURFACE, position);
                BlockPos position2 = heightmapPos.below();
                if (this.level().getFluidState(position2).getType() == Fluids.WATER) {
                    return heightmapPos;
                }
            }
        }

        return null;
    }

    private @Nullable BlockPos outOfTown(Village village) {
        BlockPos center = village.center();
        double offset = this.folk.getRandom().nextDouble() * Math.PI * 2.0;
        int amount = 40 + this.folk.getRandom().nextInt(24);
        BlockPos position =
                new BlockPos(
                        (int) (center.getX() + Math.cos(offset) * amount),
                        center.getY(),
                        (int) (center.getZ() + Math.sin(offset) * amount));
        return VillageArrivals.outdoors(this.level(), village, position);
    }

    @Override
    public boolean canContinueToUse() {
        if (this.scene == null || this.where == null) {
            return false;
        }

        if (this.folk.isSleeping()
                || this.folk.isHungry()
                || this.folk.isJailed()
                || this.folk.isUnderArrest()) {
            return false;
        }

        if (this.folk.getTradingPlayer() != null) {
            return false;
        }

        if (Events.current(this.folk) != null) {
            return false;
        }

        Village village = this.village();
        if (village == null) {
            return false;
        }

        Pastime current = Pastime.current(village, this.level().getGameTime());
        return current != null && current.scene == this.scene;
    }

    @Override
    public void start() {
        this.ticks = 0;
        this.walkTries = 0;
        this.along = null;
        this.seat = null;
        this.propInHand = false;
        this.realTool = null;
        this.resetStuck();
        Village village = this.village();
        if (!this.host
                && village != null
                && village.pastime != null
                && village.pastime.scene == this.scene) {
            village.pastime.taking++;
        }

        if (this.scene != null) {
            this.folk.setWorkStatus(this.scene.what);
        }

        this.gatherCompany();
        this.grave = null;
        if (this.scene == Pastime.Scene.GRAVE_VISIT && village != null && where != null) {
            grave = where;
            where = village.parish.visitorSpot(level(), grave, folk);
        }
        if (this.where != null) {
            this.walkTo(this.where, this.speed());
        }
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private double speed() {
        return this.scene == Pastime.Scene.COUNTRY_WALK ? 0.55 : 0.62;
    }

    private void gatherCompany() {
        if (this.scene == Pastime.Scene.FISHING_TRIP && this.host) {
            for (TownsfolkEntity along :
                    this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    this.folk.getBoundingBox().inflate(24.0),
                                    resident -> resident.isChild() && resident.isAlive())) {
                if (this.folk.getChildren().contains(along.getUUID())) {
                    this.along = along;
                    break;
                }
            }
        }
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.scene != null && this.where != null) {
            boolean isNear =
                    this.isNear(
                            this.where,
                            this.scene == Pastime.Scene.MARKET_WALK
                                    ? 10.0
                                    : grave != null ? 2.0 : 6.0);
            if (isNear) {
                switch (this.scene) {
                    case BENCH_CHAT:
                        this.tickBench();
                        break;
                    case SQUARE_GAME:
                        this.tickGame();
                        break;
                    case FISHING_TRIP:
                        this.tickFishing();
                        break;
                    case MARKET_WALK:
                        this.tickStroll();
                        break;
                    case WATCH_DRILL:
                        this.tickDrill();
                        break;
                    case GRAVE_VISIT:
                        this.tickGrave();
                        break;
                    case COUNTRY_WALK:
                        this.tickWalk();
                        break;
                    case BARD_CROWD:
                        this.tickBard();
                }

                if (this.ticks % 200 == 0) {
                    this.folk.addHappiness(2);
                    this.mixWith();
                }
            } else {
                if (this.folk.getNavigation().isDone() || this.checkStuck(80)) {
                    if (!this.walkTo(this.where, this.speed()) || ++this.walkTries > 4) {
                        this.scene = null;
                        this.where = null;
                        this.retry = 600;
                    }

                    this.resetStuck();
                }
            }
        }
    }

    private void mixWith() {
        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(6.0),
                                peer ->
                                        !peer.isSleeping()
                                                && SocialiseGoal.together(folk, peer, 4));
        if (!entitiesOfClass.isEmpty()) {
            TownsfolkEntity resident =
                    entitiesOfClass.get(this.folk.getRandom().nextInt(entitiesOfClass.size()));
            this.folk.getLookControl().setLookAt(resident, 30.0F, 30.0F);
            this.folk.addFriendship(resident.getUUID(), 1);
            resident.addFriendship(this.folk.getUUID(), 1);
            this.level()
                    .sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            this.folk.getX(),
                            this.folk.getY() + 2.1,
                            this.folk.getZ(),
                            1,
                            0.2,
                            0.1,
                            0.2,
                            0.0);
        }
    }

    private void tickBench() {
        if (this.seat == null) {
            this.seat = SitGoal.freeChairNearby(this.folk, 6, this.where);
        }

        if (this.seat != null
                && SitGoal.tryTakeSeat(this.folk, this.seat, TownsfolkEntity.Action.SIT)) {
            if (this.ticks % 60 == 0) {
                this.folk.setAction(TownsfolkEntity.Action.CHAT);
            }
        } else {
            this.folk.getNavigation().stop();
            if (this.ticks % 60 == 0) {
                this.folk.setAction(TownsfolkEntity.Action.CHAT);
            }
        }
    }

    private void tickGame() {
        if (this.ticks % 50 == 0 || this.folk.getNavigation().isDone()) {
            BlockPos position =
                    this.where.offset(
                            this.folk.getRandom().nextInt(9) - 4,
                            0,
                            this.folk.getRandom().nextInt(9) - 4);
            this.walkTo(position, this.folk.isChild() ? 0.9 : 0.7);
        }

        if (this.ticks % 30 == 0) {
            this.swing();
            this.level()
                    .sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            this.folk.getX(),
                            this.folk.getY() + 2.0,
                            this.folk.getZ(),
                            2,
                            0.3,
                            0.2,
                            0.3,
                            0.0);
        }

        if (this.ticks % 90 == 0 && this.folk.isChild()) {
            this.folk.getJumpControl().jump();
        }
    }

    private void tickFishing() {
        this.folk.getNavigation().stop();
        this.lookAt(this.where);
        if (!this.propInHand) {
            this.holdProp(new ItemStack(Items.FISHING_ROD));
        }

        this.folk.setAction(TownsfolkEntity.Action.FISH);
        if (this.ticks % 40 == 0) {
            this.swing();
        }

        if (this.ticks % 400 == 0) {
            ItemStack stack =
                    new ItemStack(
                            this.folk.getRandom().nextFloat() < 0.3F ? Items.SALMON : Items.COD, 1);
            this.folk.addToInventory(stack);
            this.folk.addHappiness(4);
            this.playSound(SoundEvents.FISHING_BOBBER_RETRIEVE, 0.8F, 1.0F);
            if (along != null && !along.isSleeping() && SocialiseGoal.together(folk, along, 5)) {
                this.along.addHappiness(8);
                this.along.addFriendship(this.folk.getUUID(), 2);
                this.folk.addFriendship(this.along.getUUID(), 2);
                this.level()
                        .sendParticles(
                                ParticleTypes.HEART,
                                this.along.getX(),
                                this.along.getY() + 1.6,
                                this.along.getZ(),
                                2,
                                0.2,
                                0.2,
                                0.2,
                                0.0);
            }
        }
    }

    private void tickStroll() {
        if (this.folk.getNavigation().isDone() || this.ticks % 120 == 0) {
            Village village = this.village();
            if (village == null) {
                return;
            }

            ArrayList<Building> list = new ArrayList<>();

            for (Building building : village.buildings.values()) {
                if (Shops.isShopType(building.type)) {
                    list.add(building);
                }
            }

            if (list.isEmpty()) {
                this.walkTo(
                        this.where.offset(
                                this.folk.getRandom().nextInt(13) - 6,
                                0,
                                this.folk.getRandom().nextInt(13) - 6),
                        0.6);
                return;
            }

            this.walkTo((list.get(this.folk.getRandom().nextInt(list.size()))).outsidePos(), 0.6);
        }
    }

    private void tickDrill() {
        if (this.host) {
            this.folk.getNavigation().stop();
            if (this.ticks % 20 == 0) {
                this.swing();
                this.folk.setAction(TownsfolkEntity.Action.WORK);
            }

            if (this.ticks % 120 == 0) {
                this.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.7F, 1.0F);

                for (TownsfolkEntity resident :
                        this.level()
                                .getEntitiesOfClass(
                                        TownsfolkEntity.class,
                                        this.folk.getBoundingBox().inflate(10.0),
                                        currentResident ->
                                                currentResident != this.folk
                                                        && currentResident.isAlive())) {
                    resident.addHappiness(2);
                }

                this.folk.addXp(2 + this.folk.getStat(Stat.STRENGTH) / 6);
            }
        } else {
            this.folk.getNavigation().stop();
            this.lookAt(this.where);
            if (this.ticks % 80 == 0) {
                this.level()
                        .sendParticles(
                                ParticleTypes.HAPPY_VILLAGER,
                                this.folk.getX(),
                                this.folk.getY() + 2.1,
                                this.folk.getZ(),
                                1,
                                0.2,
                                0.1,
                                0.2,
                                0.0);
            }
        }
    }

    private void tickGrave() {
        this.folk.getNavigation().stop();
        this.lookAt(grave != null ? grave : where);
        if (!this.propInHand) {
            Village village = this.village();
            if (village == null
                    || grave == null
                    || !village.parish.tend(level(), grave, folk, false)) return;
            ItemStack stack =
                    this.folk.takeFromInventory(
                            currentStack -> currentStack.is(ItemTags.FLOWERS), 1);
            if (stack.isEmpty() && village != null) {
                stack =
                        this.folk.buyFromStorage(
                                village, stack2 -> stack2.is(ItemTags.FLOWERS), 1, false);
            }

            if (stack.isEmpty()) {
                stack = new ItemStack(Items.POPPY);
            }

            this.holdProp(stack);
        }

        if (this.ticks % 100 == 0) {
            this.folk.setAction(TownsfolkEntity.Action.BLESS);
            this.level()
                    .sendParticles(
                            ParticleTypes.END_ROD,
                            this.folk.getX(),
                            this.folk.getY() + 1.2,
                            this.folk.getZ(),
                            3,
                            0.3,
                            0.3,
                            0.3,
                            0.0);
        }
    }

    private void tickWalk() {
        if (this.folk.getNavigation().isDone()) {
            Village village = this.village();
            BlockPos pos = village != null ? village.center() : this.folk.blockPosition();
            this.walkTo(this.ticks > 500 ? pos : this.where, 0.55);
        }

        if (this.ticks % 160 == 0) {
            this.folk.addHappiness(2);
        }
    }

    private void tickBard() {
        if (!this.host) {
            this.folk.getNavigation().stop();
            this.lookAt(this.where);
            if (this.ticks % 40 == 0 && this.folk.getRandom().nextFloat() < 0.3F) {
                this.folk.getJumpControl().jump();
            }
        } else {
            this.folk.getNavigation().stop();
            if (!this.propInHand) {
                this.holdProp(new ItemStack(ModItems.FLUTE.get()));
            }

            this.folk.setAction(TownsfolkEntity.Action.FLUTE);
            if (this.ticks % 6 == 0) {
                this.level()
                        .playSound(
                                (Player) null,
                                this.folk.blockPosition(),
                                SoundEvents.NOTE_BLOCK_FLUTE.value(),
                                SoundSource.RECORDS,
                                0.9F,
                                0.7F + this.folk.getRandom().nextFloat() * 0.8F);
                this.level()
                        .sendParticles(
                                ParticleTypes.NOTE,
                                this.folk.getX(),
                                this.folk.getY() + 2.2,
                                this.folk.getZ(),
                                1,
                                0.3,
                                0.1,
                                0.3,
                                0.0);
            }

            if (this.ticks % 200 == 0) {
                for (TownsfolkEntity resident :
                        this.level()
                                .getEntitiesOfClass(
                                        TownsfolkEntity.class,
                                        this.folk.getBoundingBox().inflate(12.0),
                                        currentResident ->
                                                currentResident != this.folk
                                                        && currentResident.isAlive())) {
                    resident.addHappiness(3);
                }

                this.folk.addXp(4);
            }
        }
    }

    private void holdProp(ItemStack stack) {
        this.realTool = this.folk.getItemInHand(InteractionHand.MAIN_HAND).copy();
        this.folk.setItemInHand(InteractionHand.MAIN_HAND, stack);
        this.propInHand = true;
    }

    @Override
    public void stop() {
        this.folk.getNavigation().stop();
        SitGoal.standUp(this.folk);
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        this.folk.setWorkStatus(Component.empty());
        if (this.propInHand) {
            if (this.scene == Pastime.Scene.GRAVE_VISIT) {
                this.level()
                        .sendParticles(
                                ParticleTypes.HAPPY_VILLAGER,
                                this.folk.getX(),
                                this.folk.getY() + 0.6,
                                this.folk.getZ(),
                                6,
                                0.4,
                                0.2,
                                0.4,
                                0.0);
            }

            this.folk.setItemInHand(
                    InteractionHand.MAIN_HAND,
                    this.realTool == null ? ItemStack.EMPTY : this.realTool);
            this.propInHand = false;
            this.realTool = null;
        }

        Village village = this.village();
        if (village != null
                && this.host
                && village.pastime != null
                && village.pastime.host.equals(this.folk.getUUID())) {
            village.pastime = null;
        }

        this.scene = null;
        this.where = null;
        this.seat = null;
        this.along = null;
        this.host = false;
        this.retry = 1200 + this.folk.getRandom().nextInt(1200);
    }
}
