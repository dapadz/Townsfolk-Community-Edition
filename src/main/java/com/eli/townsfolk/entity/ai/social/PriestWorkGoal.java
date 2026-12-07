package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.culture.ChurchFunds;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.production.Mineshaft;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/** Manages the priest's duties at the village church. */
public class PriestWorkGoal extends AbstractWorkGoal {
    private static final int BLESS_RADIUS = 5;
    private static final int SEARCH = 24;
    private static final int BLESS_TICKS = 6000;
    private static final int BLESS_COOLDOWN = 1200;
    private static final int BLESS_RANGE = 25;
    private PriestWorkGoal.Rite rite = PriestWorkGoal.Rite.SERVICE;
    private @Nullable TownsfolkEntity patient;
    private int ringScan = 1;
    private int blessCooldown;
    private @Nullable TownsfolkEntity blessTarget;
    private @Nullable TownsfolkEntity almsTarget;
    private int almsScan;
    private long almsBrokeAt = -4611686018427387904L;
    private static final int ALMS = 300;
    private final Map<UUID, Long> almsSkip = new HashMap<>();
    private long almsSetOutAt;
    private int stipendCheck;
    private int blessScan;
    private int patientScan;
    private @Nullable Building shaftMine;
    private int shaftScan;
    private final Map<Long, Long> shaftRested = new HashMap<>();
    private static final int FILL_LIMIT = 600;

    public PriestWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.PRIEST);
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.CROSS;
    }

    @Override
    protected boolean requiresWorkplace() {
        return false;
    }

    @Override
    protected Component idleReason() {
        return Text.t("text.townsfolk.priestworkgoal.all_is_well_nobody_to_tend_to.cafec2");
    }

    @Override
    protected double reach() {
        return this.rite == PriestWorkGoal.Rite.HEAL ? 2.6 : 3.0;
    }

    @Override
    protected int duration() {
        return switch (this.rite) {
            case SERVICE -> 180;
            case HEAL -> 70;
            case BLESS -> 80;
            case FIELD -> 100;
            case SAPLING -> 90;
            case ALMS -> 40;
            case SHAFT -> 160;
        };
    }

    @Override
    protected int xpPerAction() {
        return switch (this.rite) {
            case SERVICE -> 5;
            case HEAL -> 14;
            case BLESS -> 12;
            case FIELD, SAPLING -> 10;
            case ALMS -> 10;
            case SHAFT -> 30;
        };
    }

    @Override
    protected boolean needDeposit() {
        return this.folk.inventoryCount() >= 16 || this.folk.inventoryFull();
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        Village village = this.requireVillage();
        if (this.workplace == null) {
            this.workplace =
                    com.eli.townsfolk.village.building.ProfessionBuildings.workplace(this.folk);
        }

        if (--this.stipendCheck <= 0
                && this.workplace != null
                && this.isNear(this.workplace.center(), 12.0)) {
            this.stipendCheck = 30;
            this.takeStipend();
        }

        if (this.workplace != null && this.isServiceTime()) {
            this.rite = PriestWorkGoal.Rite.SERVICE;
            return this.workplace.frontPos(this.level());
        }

        this.patient = this.findPatient();
        if (this.patient != null) {
            this.rite = PriestWorkGoal.Rite.HEAL;
            return this.patient.blockPosition();
        }

        TownsfolkEntity almsTarget = this.findNeedy(village);
        if (almsTarget != null) {
            this.almsTarget = almsTarget;
            this.almsSetOutAt = this.level().getGameTime();
            this.rite = PriestWorkGoal.Rite.ALMS;
            return almsTarget.blockPosition();
        }

        if (this.hasRequiredTool()) {
            if (this.blessCooldown <= 0) {
                this.blessTarget = this.findUnblessed();
                if (this.blessTarget != null) {
                    this.rite = PriestWorkGoal.Rite.BLESS;
                    return this.blessTarget.blockPosition();
                }
            }

            BlockPos pos = this.findUnripeCrop(village);
            if (pos != null) {
                this.rite = PriestWorkGoal.Rite.FIELD;
                return pos;
            }

            BlockPos position = this.findSapling(village);
            if (position != null) {
                this.rite = PriestWorkGoal.Rite.SAPLING;
                return position;
            }

            BlockPos pos2 = this.findSpentShaft(village);
            if (pos2 != null) {
                this.rite = PriestWorkGoal.Rite.SHAFT;
                return pos2;
            }
        }

        if (this.workplace != null) {
            this.rite = PriestWorkGoal.Rite.SERVICE;
            return this.workplace.frontPos(this.level());
        } else {
            return null;
        }
    }

    private boolean isServiceTime() {
        return false;
    }

    private @Nullable TownsfolkEntity findUnblessed() {
        if (--this.blessScan > 0) {
            return null;
        }

        this.blessScan = 6;
        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(25.0, 12.0, 25.0),
                                resident ->
                                        resident != this.folk
                                                && resident.isAlive()
                                                && !resident.isSleeping()
                                                && !resident.isBlessed()
                                                && resident.isResident());
        if (entitiesOfClass.isEmpty()) {
            return null;
        }

        TownsfolkEntity currentResident = null;
        int count = Integer.MIN_VALUE;

        for (TownsfolkEntity resident2 : entitiesOfClass) {
            int amount =
                    (resident2.isWorking() ? 20 : 0)
                            + resident2.getLevel()
                            - (int) (resident2.distanceToSqr(this.folk) / 40.0);
            if (resident2.getProfession() == Profession.GUARD) {
                amount += 25;
            }

            if (amount > count) {
                count = amount;
                currentResident = resident2;
            }
        }

        return currentResident;
    }

    private @Nullable TownsfolkEntity findPatient() {
        if (--this.patientScan > 0) {
            return null;
        }

        this.patientScan = 4;
        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(24.0, 12.0, 24.0),
                                resident ->
                                        resident != this.folk
                                                && resident.isAlive()
                                                && resident.getHealth()
                                                        < resident.getMaxHealth() - 0.5F);
        TownsfolkEntity currentResident = null;
        float factor = 1.0F;

        for (TownsfolkEntity resident2 : entitiesOfClass) {
            float factor2 = resident2.getHealth() / resident2.getMaxHealth();
            if (factor2 < factor) {
                factor = factor2;
                currentResident = resident2;
            }
        }

        return currentResident;
    }

    private @Nullable BlockPos findUnripeCrop(Village village) {
        Building nearest = village.nearest(BuildingType.FARM, this.folk.blockPosition());
        if (nearest == null) {
            return null;
        }

        var workstations = nearest.workstations;
        if (workstations.isEmpty()) {
            return null;
        }

        int roll = this.folk.getRandom().nextInt(workstations.size());

        for (int index = 0; index < workstations.size(); index++) {
            BlockPos pos = workstations.get((roll + index) % workstations.size());
            BlockPos position = pos.above();
            if (this.isUnripe(this.state(position))) {
                return position.immutable();
            }
        }

        return null;
    }

    private boolean isUnripe(BlockState state) {
        if (state.getBlock() instanceof CropBlock cropBlock) {
            return !cropBlock.isMaxAge(state);
        } else {
            return !state.is(Blocks.SUGAR_CANE) && !state.is(Blocks.BAMBOO) ? false : false;
        }
    }

    private @Nullable BlockPos findSapling(Village village) {
        BlockPos position = this.folk.blockPosition();
        byte value = 20;
        byte input = 4;
        int ringScan = this.ringScan;

        for (int index = 0; index < input; index++) {
            int amount = (ringScan - 1 + index) % value + 1;
            this.ringScan = amount + 1 > value ? 1 : amount + 1;

            for (int index2 = -amount; index2 <= amount; index2++) {
                for (int index3 = 0; index3 < 4; index3++) {
                    int count =
                            switch (index3) {
                                case 0 -> index2;
                                case 1 -> index2;
                                case 2 -> -amount;
                                default -> amount;
                            };

                    int quantity =
                            switch (index3) {
                                case 0 -> -amount;
                                case 1 -> amount;
                                case 2 -> index2;
                                default -> index2;
                            };
                    if (index3 < 2 || index2 != -amount && index2 != amount) {
                        for (int index4 = -4; index4 <= 4; index4++) {
                            BlockPos position2 = position.offset(count, index4, quantity);
                            BlockState state = this.state(position2);
                            if (state.getBlock() instanceof SaplingBlock
                                    && !this.isBlacklisted(position2)) {
                                this.ringScan = 1;
                                return position2.immutable();
                            }
                        }
                    }
                }
            }
        }

        return null;
    }

    @Override
    public void tick() {
        if (this.blessCooldown > 0) {
            this.blessCooldown--;
        }

        if (this.phase == AbstractWorkGoal.Phase.WALK
                && this.rite == PriestWorkGoal.Rite.HEAL
                && this.patient != null
                && this.patient.isAlive()) {
            this.target = this.patient.blockPosition();
            if (this.folk.tickCount % 20 == 0) {
                this.walkTo(this.target, 0.62);
            }
        }

        if (this.phase == AbstractWorkGoal.Phase.WALK
                && this.rite == PriestWorkGoal.Rite.BLESS
                && this.blessTarget != null
                && this.blessTarget.isAlive()) {
            this.target = this.blessTarget.blockPosition();
            if (this.folk.tickCount % 20 == 0) {
                this.walkTo(this.target, 0.62);
            }
        }

        if (this.rite == PriestWorkGoal.Rite.ALMS && this.almsTarget != null) {
            long gameTime = this.level().getGameTime();
            if (this.phase == AbstractWorkGoal.Phase.IDLE
                    || !this.almsTarget.isAlive()
                    || gameTime - this.almsSetOutAt > 600L) {
                this.almsSkip.put(this.almsTarget.getUUID(), gameTime + 6000L);
                this.almsTarget = null;
                if (this.phase == AbstractWorkGoal.Phase.WALK) {
                    this.phase = AbstractWorkGoal.Phase.IDLE;
                    this.target = null;
                }
            } else if (this.phase == AbstractWorkGoal.Phase.WALK) {
                this.target = this.almsTarget.blockPosition();
                if (this.folk.tickCount % 20 == 0) {
                    this.walkTo(this.target, 0.62);
                }
            }
        }

        super.tick();
        if (this.phase == AbstractWorkGoal.Phase.ACT) {
            this.folk.setAction(TownsfolkEntity.Action.BLESS);
            if (this.folk.tickCount % 6 == 0) {
                this.level()
                        .sendParticles(
                                ParticleTypes.END_ROD,
                                this.folk.getX(),
                                this.folk.getY() + 2.1,
                                this.folk.getZ(),
                                1,
                                0.35,
                                0.1,
                                0.35,
                                0.005);
            }

            if (this.folk.tickCount % 40 == 0) {
                this.level()
                        .playSound(
                                (Player) null,
                                this.folk.blockPosition(),
                                SoundEvents.AMETHYST_BLOCK_CHIME,
                                SoundSource.NEUTRAL,
                                0.5F,
                                0.9F + this.folk.getRandom().nextFloat() * 0.3F);
            }
        }
    }

    @Override
    protected void swing() {}

    @Override
    protected void performAction(BlockPos pos) {
        switch (this.rite) {
            case SERVICE:
                this.service();
                break;
            case HEAL:
                this.heal();
                break;
            case BLESS:
                this.blessVillager();
                break;
            case FIELD:
                this.blessField(pos);
                break;
            case SAPLING:
                this.blessSapling(pos);
                break;
            case ALMS:
                this.giveAlms();
                break;
            case SHAFT:
                this.regenerateShaft();
        }

        this.folk.setAction(TownsfolkEntity.Action.IDLE);
    }

    private void heal() {
        if (this.patient != null && this.patient.isAlive()) {
            float factor =
                    4.0F + this.folk.getStat(Stat.CHARISMA) * 0.3F + this.folk.getLevel() * 0.5F;
            this.patient.heal(factor);
            this.patient.addHappiness(5);
            this.folk.addHappiness(2);
            this.level()
                    .sendParticles(
                            ParticleTypes.HEART,
                            this.patient.getX(),
                            this.patient.getY() + 2.0,
                            this.patient.getZ(),
                            5,
                            0.35,
                            0.3,
                            0.35,
                            0.0);
            this.level()
                    .sendParticles(
                            ParticleTypes.END_ROD,
                            this.patient.getX(),
                            this.patient.getY() + 1.2,
                            this.patient.getZ(),
                            12,
                            0.4,
                            0.6,
                            0.4,
                            0.02);
            this.level()
                    .playSound(
                            (Player) null,
                            this.patient.blockPosition(),
                            SoundEvents.BEACON_ACTIVATE,
                            SoundSource.NEUTRAL,
                            0.35F,
                            1.6F);
            this.patient = null;
        }
    }

    private void blessVillager() {
        if (this.blessTarget != null && this.blessTarget.isAlive()) {
            int amount = 1 + this.folk.getLevel() / 5 + this.folk.getStat(Stat.CHARISMA) / 8;
            this.blessTarget.bless(amount, 6000);
            this.blessTarget.addHappiness(6);
            this.folk.addHappiness(2);
            this.blessCooldown = 1200;
            this.level()
                    .sendParticles(
                            ParticleTypes.END_ROD,
                            this.blessTarget.getX(),
                            this.blessTarget.getY() + 1.1,
                            this.blessTarget.getZ(),
                            24,
                            0.35,
                            0.9,
                            0.35,
                            0.02);
            this.level()
                    .sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            this.blessTarget.getX(),
                            this.blessTarget.getY() + 2.0,
                            this.blessTarget.getZ(),
                            4,
                            0.3,
                            0.2,
                            0.3,
                            0.0);
            this.level()
                    .playSound(
                            (Player) null,
                            this.blessTarget.blockPosition(),
                            SoundEvents.BEACON_POWER_SELECT,
                            SoundSource.NEUTRAL,
                            0.5F,
                            1.4F);
            this.blessTarget = null;
        } else {
            this.blessTarget = null;
        }
    }

    private void blessField(BlockPos pos) {
        int total = 0;
        int amount = 1 + this.folk.getLevel() / 3 + this.bonus(Stat.INTELLIGENCE);

        for (BlockPos position :
                BlockPos.betweenClosed(pos.offset(-5, -1, -5), pos.offset(5, 1, 5))) {
            BlockState state = this.state(position);
            if (state.getBlock() instanceof BonemealableBlock bonemealableBlock
                    && !(state.getBlock() instanceof SaplingBlock)
                    && isCrop(state)) {
                BlockPos position2 = position.immutable();
                boolean enabled = false;

                for (int index = 0; index < amount; index++) {
                    BlockState blockState = this.state(position2);
                    if (!(blockState.getBlock() instanceof BonemealableBlock bonemealableBlock2)
                            || !bonemealableBlock2.isValidBonemealTarget(
                                    this.level(), position2, blockState)) {
                        break;
                    }

                    bonemealableBlock2.performBonemeal(
                            this.level(), this.folk.getRandom(), position2, blockState);
                    enabled = true;
                }

                if (enabled) {
                    total++;
                    this.level()
                            .sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    position2.getX() + 0.5,
                                    position2.getY() + 0.6,
                                    position2.getZ() + 0.5,
                                    3,
                                    0.3,
                                    0.2,
                                    0.3,
                                    0.0);
                }

                if (total > 90) {
                    break;
                }
            }
        }

        if (total > 0) {
            this.level()
                    .playSound(
                            (Player) null,
                            pos,
                            SoundEvents.AMETHYST_BLOCK_RESONATE,
                            SoundSource.NEUTRAL,
                            0.7F,
                            1.1F);
            this.folk.addHappiness(1);
        } else {
            this.blacklist(pos);
        }
    }

    private static boolean isCrop(BlockState state) {
        return state.getBlock() instanceof CropBlock
                ? true
                : state.is(Blocks.SWEET_BERRY_BUSH)
                        || state.is(Blocks.COCOA)
                        || state.is(Blocks.NETHER_WART)
                        || state.is(Blocks.SUGAR_CANE)
                        || state.is(Blocks.BAMBOO_SAPLING)
                        || state.is(Blocks.MELON_STEM)
                        || state.is(Blocks.PUMPKIN_STEM)
                        || state.is(Blocks.CAVE_VINES)
                        || state.is(Blocks.CAVE_VINES_PLANT);
    }

    private void blessSapling(BlockPos pos) {
        BlockState state = this.state(pos);
        if (!(state.getBlock() instanceof SaplingBlock saplingBlock)) {
            this.blacklist(pos);
        } else {
            for (int index = 0; index < 4; index++) {
                BlockState blockState = this.state(pos);
                if (!(blockState.getBlock() instanceof SaplingBlock saplingBlock2)
                        || !saplingBlock2.isValidBonemealTarget(this.level(), pos, blockState)) {
                    break;
                }

                saplingBlock2.performBonemeal(this.level(), this.folk.getRandom(), pos, blockState);
            }

            if (this.state(pos).getBlock() instanceof SaplingBlock) {
                this.blacklist(pos);
            } else {
                this.level()
                        .sendParticles(
                                ParticleTypes.END_ROD,
                                pos.getX() + 0.5,
                                pos.getY() + 1.5,
                                pos.getZ() + 0.5,
                                20,
                                0.5,
                                1.2,
                                0.5,
                                0.03);
                this.level()
                        .playSound(
                                (Player) null,
                                pos,
                                SoundEvents.AMETHYST_BLOCK_RESONATE,
                                SoundSource.NEUTRAL,
                                0.8F,
                                0.9F);
                this.folk.addHappiness(2);
            }
        }
    }

    private void service() {
        if (this.workplace != null) {
            this.takeStipend();
            this.lookAt(this.workplace.insidePos());
            this.folk.setAction(TownsfolkEntity.Action.BLESS);
            var entitiesOfClass =
                    this.level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    this.workplace.aabb(),
                                    resident ->
                                            resident != this.folk
                                                    && resident.isAlive()
                                                    && !resident.isSleeping());
            int amount = 3 + this.folk.getStat(Stat.CHARISMA) / 4;

            for (TownsfolkEntity currentResident : entitiesOfClass) {
                currentResident.addHappiness(amount);
                if (currentResident.getHealth() < currentResident.getMaxHealth()) {
                    currentResident.heal(1.0F);
                }

                this.level()
                        .sendParticles(
                                ParticleTypes.HAPPY_VILLAGER,
                                currentResident.getX(),
                                currentResident.getY() + 1.9,
                                currentResident.getZ(),
                                2,
                                0.3,
                                0.2,
                                0.3,
                                0.0);
            }

            this.folk.addHappiness(1);
            this.folk.addXp(entitiesOfClass.size() * 3);
        }
    }

    private void takeStipend() {
        ChurchFunds.takeStipend(this.folk, this.workplace);
    }

    @Override
    public void stop() {
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        super.stop();
        this.patient = null;
        this.blessTarget = null;
        this.almsTarget = null;
        this.shaftMine = null;
    }

    private @Nullable BlockPos findSpentShaft(Village village) {
        if (--this.shaftScan > 0) {
            return null;
        }

        this.shaftScan = 100;
        long gameTime = this.level().getGameTime();
        this.shaftRested.values().removeIf(value -> value <= gameTime);
        Building shaftMine = null;
        double bestDistance = Double.MAX_VALUE;

        for (Building building : village.buildingsOf(BuildingType.MINE)) {
            long key = Mineshaft.key(building);
            if (!this.shaftRested.containsKey(key)
                    && village.dugIn(key).size() >= 24
                    && !village.shaftWorked(key, gameTime)
                    && this.level().isLoaded(building.doorPos)
                    && Mineshaft.spent(this.level(), village, building)
                    && !this.occupied(building)) {
                double distanceSquared = building.center().distSqr(this.folk.blockPosition());
                if (distanceSquared < bestDistance) {
                    bestDistance = distanceSquared;
                    shaftMine = building;
                }
            }
        }

        if (shaftMine == null) {
            return null;
        }

        this.shaftMine = shaftMine;
        return shaftMine.outsidePos();
    }

    private boolean occupied(Building building) {
        BlockPos doorPos = building.doorPos;
        BlockPos pos = Mineshaft.at(building, 32);
        AABB bounds =
                new AABB(
                        Math.min(doorPos.getX(), pos.getX()) - 1,
                        doorPos.getY() - 1,
                        Math.min(doorPos.getZ(), pos.getZ()) - 1,
                        Math.max(doorPos.getX(), pos.getX()) + 2,
                        doorPos.getY() + 3,
                        Math.max(doorPos.getZ(), pos.getZ()) + 2);
        return !this.level()
                .getEntitiesOfClass(
                        LivingEntity.class,
                        bounds,
                        target -> target != this.folk && target.isAlive())
                .isEmpty();
    }

    private void regenerateShaft() {
        Building shaftMine = this.shaftMine;
        this.shaftMine = null;
        if (shaftMine != null) {
            Village village = this.village();
            if (village != null) {
                long key = Mineshaft.key(shaftMine);
                this.shaftRested.put(key, this.level().getGameTime() + 200L);
                ArrayList<BlockPos> posList = new ArrayList<>();

                for (long time : village.dugIn(key)) {
                    posList.add(BlockPos.of(time));
                }

                if (!posList.isEmpty()) {
                    BlockPos doorPos = shaftMine.doorPos;
                    posList.sort(
                            Comparator.<BlockPos>comparingDouble(pos -> pos.distSqr(doorPos))
                                    .reversed());
                    if (!this.occupied(shaftMine)
                            && !village.shaftWorked(key, this.level().getGameTime())) {
                        int total = 0;
                        int total2 = 0;

                        for (BlockPos position : posList) {
                            if (total >= 600) {
                                break;
                            }

                            if (this.level().isLoaded(position)) {
                                BlockState state = this.state(position);
                                boolean enabled =
                                        !state.getFluidState().isEmpty()
                                                && state.getCollisionShape(this.level(), position)
                                                        .isEmpty();
                                if (!state.isAir()
                                        && !enabled
                                        && !state.is(Blocks.TORCH)
                                        && !state.is(Blocks.WALL_TORCH)) {
                                    village.forgetDug(key, position);
                                } else {
                                    BlockState blockState = this.seedRock(position);
                                    this.level().setBlock(position, blockState, 34);
                                    if (Mineshaft.isOre(blockState)) {
                                        total2++;
                                    }

                                    village.forgetDug(key, position);
                                    total++;
                                }
                            }
                        }

                        if (total != 0) {
                            this.shaftRested.put(key, this.level().getGameTime() + 1200L);
                            this.level().blockUpdated(doorPos, Blocks.STONE);
                            this.level()
                                    .sendParticles(
                                            ParticleTypes.END_ROD,
                                            doorPos.getX() + 0.5,
                                            doorPos.getY() + 1.2,
                                            doorPos.getZ() + 0.5,
                                            40,
                                            0.6,
                                            0.8,
                                            0.6,
                                            0.05);
                            this.level()
                                    .playSound(
                                            (Player) null,
                                            doorPos,
                                            SoundEvents.BEACON_ACTIVATE,
                                            SoundSource.NEUTRAL,
                                            1.0F,
                                            0.7F);
                            this.folk.addHappiness(4);
                            village.record(
                                    Calendar.day(this.level()),
                                    VillageEvent.Kind.NOTE,
                                    Text.t(
                                            "text.townsfolk.priestworkgoal.s_blessed_the_mine_the_rock_has_closed_ove.aaabba",
                                            this.folk.getFullName(),
                                            total,
                                            total2));
                            this.folk.setWorkStatus(
                                    Text.t(
                                            "text.townsfolk.priestworkgoal.blessing_the_rock_back_into_the_mine.1ab717"));
                        }
                    } else {
                        this.folk.setWorkStatus(
                                Text.t(
                                        "text.townsfolk.priestworkgoal.somebody_is_still_working_the_shaft.d69ebe"));
                    }
                }
            }
        }
    }

    private BlockState seedRock(BlockPos pos) {
        boolean enabled = pos.getY() < 0;
        RandomSource random = this.folk.getRandom();
        float factor = 0.1F + Math.min(0.08F, this.folk.getLevel() * 0.004F);
        if (random.nextFloat() >= factor) {
            return (enabled ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
        }

        float roll = random.nextFloat();
        Block block;
        if (roll < 0.3F) {
            block = enabled ? Blocks.DEEPSLATE_COAL_ORE : Blocks.COAL_ORE;
        } else if (roll < 0.58F) {
            block = enabled ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE;
        } else if (roll < 0.76F) {
            block = enabled ? Blocks.DEEPSLATE_COPPER_ORE : Blocks.COPPER_ORE;
        } else if (roll < 0.86F) {
            block = enabled ? Blocks.DEEPSLATE_REDSTONE_ORE : Blocks.REDSTONE_ORE;
        } else if (roll < 0.93F) {
            block = enabled ? Blocks.DEEPSLATE_LAPIS_ORE : Blocks.LAPIS_ORE;
        } else if (roll < 0.98F) {
            block = enabled ? Blocks.DEEPSLATE_GOLD_ORE : Blocks.GOLD_ORE;
        } else {
            block = enabled ? Blocks.DEEPSLATE_DIAMOND_ORE : Blocks.DIAMOND_ORE;
        }

        return block.defaultBlockState();
    }

    private @Nullable TownsfolkEntity findNeedy(Village village) {
        if (--this.almsScan > 0) {
            return null;
        }

        this.almsScan = 4;
        long gameTime = this.level().getGameTime();
        if (gameTime - this.almsBrokeAt < 200L) {
            return null;
        }

        this.almsSkip.values().removeIf(value -> value <= gameTime);
        TownsfolkEntity resident = null;

        for (TownsfolkEntity currentResident : village.residents()) {
            if (currentResident != this.folk
                    && currentResident.isAlive()
                    && !currentResident.isSleeping()
                    && !currentResident.isJailed()
                    && !this.almsSkip.containsKey(currentResident.getUUID())
                    && currentResident.needsAlms()
                    && (resident == null || currentResident.getHunger() < resident.getHunger())) {
                resident = currentResident;
            }
        }

        if (resident == null) {
            return null;
        } else if (ChurchFunds.balance(this.level(), this.workplace) == 0) {
            this.almsBrokeAt = this.level().getGameTime();
            return null;
        } else {
            return resident;
        }
    }

    private void giveAlms() {
        TownsfolkEntity almsTarget = this.almsTarget;
        this.almsTarget = null;
        if (almsTarget != null && almsTarget.isAlive() && almsTarget.needsAlms()) {
            if (almsTarget.distanceToSqr(this.folk) > 25.0) {
                this.almsSkip.put(almsTarget.getUUID(), this.level().getGameTime() + 2400L);
            } else {
                Village village = this.village();
                if (village != null) {
                    int count = ChurchFunds.giveAlms(this.folk, this.workplace, almsTarget);
                    if (count <= 0) {
                        this.almsBrokeAt = this.level().getGameTime();
                    } else {
                        this.folk.addHappiness(3);
                        this.lookAt(almsTarget.blockPosition());
                        this.level()
                                .sendParticles(
                                        ParticleTypes.HAPPY_VILLAGER,
                                        almsTarget.getX(),
                                        almsTarget.getY() + 2.0,
                                        almsTarget.getZ(),
                                        6,
                                        0.35,
                                        0.3,
                                        0.35,
                                        0.0);
                        this.level()
                                .playSound(
                                        (Player) null,
                                        almsTarget.blockPosition(),
                                        SoundEvents.AMETHYST_BLOCK_CHIME,
                                        SoundSource.NEUTRAL,
                                        0.6F,
                                        1.3F);
                        var message =
                                Text.t(
                                        "text.townsfolk.priestworkgoal.s_gives_s_s_emeralds_in_charity.c9d3bd",
                                        this.folk.getFullName(),
                                        almsTarget.getFullName(),
                                        Economy.format(count));

                        for (ServerPlayer player : this.level().players()) {
                            if (player.distanceToSqr(this.folk) < 2304.0) {
                                player.displayClientMessage(
                                        Text.literal(message).withStyle(ChatFormatting.GOLD),
                                        false);
                            }
                        }
                    }
                }
            }
        }
    }

    private enum Rite {
        SERVICE,
        HEAL,
        BLESS,
        FIELD,
        SAPLING,
        ALMS,
        SHAFT;
    }
}
