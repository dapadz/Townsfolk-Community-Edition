package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.AbstractWorkGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.economy.TavernAccount;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.work.ResidentRoutine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Coordinates a bard's performance at the assigned venue. */
public class BardWorkGoal extends AbstractWorkGoal {
    private Building stage;
    private static final int[] NOTES = new int[] {0, 2, 4, 5, 7, 9, 11, 12, 14, 16};

    public BardWorkGoal(TownsfolkEntity resident) {
        super(resident, Profession.BARD);
    }

    @Override
    protected boolean requiresWorkplace() {
        return false;
    }

    @Override
    public boolean canUse() {
        if (folk.isJailed() || folk.isUnderArrest() || folk.isIll()) return false;
        boolean canUse = super.canUse();
        if (canUse) {
            return true;
        } else {
            return this.retry > 0
                    ? false
                    : this.tavernOpen()
                            && !this.folk.isSleeping()
                            && this.folk.getHunger() >= 12
                            && !Events.excusedFromWork(this.folk);
        }
    }

    @Override
    public boolean canContinueToUse() {
        return !this.finished
                && !ResidentRoutine.dayOff(folk)
                && (this.isDaytime() || this.tavernOpen())
                && !this.folk.isSleeping()
                && this.folk.getHunger() >= 8
                && this.folk.getVillage() != null;
    }

    @Override
    protected ToolKind requiredTool() {
        return ToolKind.FLUTE;
    }

    @Override
    protected Component idleReason() {
        return Text.t("text.townsfolk.bardworkgoal.nobody_about_to_play_to.15cd17");
    }

    @Override
    protected @Nullable BlockPos findTarget() {
        Village village = this.requireVillage();
        stage = null;
        var building = ProfessionBuildings.workplace(this.folk);
        if (building != null
                && ResidentRoutine.venueOpen(level().getDayTime(), village, building.type)) {
            if (!building.venuePolicy.events()) return null;
            stage = building;
            var path =
                    com.eli.townsfolk.entity.ai.nav.NavigationTargets.buildingPath(
                            this.folk, building);
            if (path != null && !building.contains(this.folk.blockPosition()))
                return path.getTarget();
            if (building.contains(this.folk.blockPosition())) return this.folk.blockPosition();
            return null;
        }

        var entitiesOfClass =
                this.level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                this.folk.getBoundingBox().inflate(30.0, 12.0, 30.0),
                                resident ->
                                        resident != this.folk
                                                && resident.isAlive()
                                                && !resident.isSleeping());
        if (!entitiesOfClass.isEmpty() && this.folk.getRandom().nextFloat() < 0.7F) {
            TownsfolkEntity currentResident =
                    entitiesOfClass.get(this.folk.getRandom().nextInt(entitiesOfClass.size()));
            return currentResident
                    .blockPosition()
                    .offset(
                            this.folk.getRandom().nextInt(5) - 2,
                            0,
                            this.folk.getRandom().nextInt(5) - 2);
        } else {
            Building site = village.townHall();
            BlockPos pos = site != null ? site.outsidePos() : village.center();
            return pos.offset(
                    this.folk.getRandom().nextInt(9) - 4, 0, this.folk.getRandom().nextInt(9) - 4);
        }
    }

    private boolean tavernOpen() {
        Village village = this.village();
        if (village == null) return false;
        var assignment = village.farms.get(folk.getUUID());
        var venue = assignment == null ? null : village.buildings.get(assignment.building());
        return venue == null
                ? ResidentRoutine.tavernOpen(level().getDayTime(), village)
                : venue.venuePolicy.events()
                        && ResidentRoutine.venueOpen(level().getDayTime(), village, venue.type);
    }

    @Override
    protected double reach() {
        return 2.0;
    }

    @Override
    protected int duration() {
        return 120;
    }

    @Override
    public void tick() {
        super.tick();
        if (this.phase == AbstractWorkGoal.Phase.ACT) {
            if (this.folk.hasTool()) {
                this.folk.setAction(TownsfolkEntity.Action.FLUTE);
                if (this.folk.getMainHandItem().isEmpty()) {
                    this.folk.showTool(true);
                }
            }

            if (this.folk.hasTool() && this.folk.tickCount % 7 == 0) {
                int count = NOTES[this.folk.getRandom().nextInt(NOTES.length)];
                float factor = (float) Math.pow(2.0, (count - 12) / 12.0);
                this.level()
                        .playSound(
                                (Player) null,
                                this.folk.blockPosition(),
                                SoundEvents.NOTE_BLOCK_FLUTE.value(),
                                SoundSource.NEUTRAL,
                                0.9F,
                                factor);
                double distance = Math.toRadians(this.folk.getYRot());
                double offset =
                        this.folk.getX() - Math.sin(distance) * 0.34 - Math.cos(distance) * 0.34;
                double offset2 =
                        this.folk.getZ() + Math.cos(distance) * 0.34 - Math.sin(distance) * 0.34;
                this.level()
                        .sendParticles(
                                ParticleTypes.NOTE,
                                offset,
                                this.folk.getY() + 1.58,
                                offset2,
                                1,
                                0.08,
                                0.06,
                                0.08,
                                count / 24.0);
            }
        }
    }

    @Override
    public void stop() {
        this.folk.setAction(TownsfolkEntity.Action.IDLE);
        super.stop();
    }

    @Override
    protected void performAction(BlockPos pos) {
        if (!folk.hasTool()
                || stage != null
                        && (!stage.contains(folk.blockPosition()) || !stage.venuePolicy.events()))
            return;
        var village = requireVillage();
        int range = 8 + folk.getStat(Stat.CHARISMA) / 2;
        int reward = 2 + bonus(Stat.CHARISMA);
        int cap = Math.min(10, 2 + folk.getStat(Stat.CHARISMA) / 3 + folk.getLevel() / 4);
        var audience =
                level().getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(range),
                                listener ->
                                        listener != folk
                                                && listener.isAlive()
                                                && !listener.isSleeping()
                                                && folk.hasLineOfSight(listener)
                                                && (stage == null
                                                        ? village.buildingAt(
                                                                        Hospitality.place(listener))
                                                                == null
                                                        : stage.contains(
                                                                Hospitality.place(listener))));
        for (var listener : audience) {
            listener.addHappiness(reward);
            level().sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            listener.getX(),
                            listener.getY() + 1.8,
                            listener.getZ(),
                            2,
                            .2,
                            .2,
                            .2,
                            0);
            if (listener.isChild() || TavernAccount.rate(listener.getProfession()) > 0) continue;
            int tip = 1 + folk.getRandom().nextInt(cap);
            if (stage != null) {
                stage.tavern.performance(level(), stage, folk, listener, tip);
            } else {
                // Street performances are independent of every inn, with one optional tip per
                // listener per day.
                var data = listener.getPersistentData();
                long day = com.eli.townsfolk.village.Calendar.day(level());
                if (data.contains("townsfolk:bard_tip_day")
                        && data.getLong("townsfolk:bard_tip_day") == day) continue;
                data.putLong("townsfolk:bard_tip_day", day);
                int disposable =
                        Math.max(
                                0,
                                listener.spendable()
                                        - com.eli.townsfolk.village.economy.VillageEconomy
                                                .FOOD_RESERVE);
                folk.earn(listener.spend(Math.min(tip, disposable / 10)));
            }
        }
        folk.addHappiness(1);
        folk.addXp(audience.size() * 2);
        if (audience.isEmpty()) folk.setWorkStatus(idleReason());
        else {
            folk.clearThought(Thought.UNPAID);
            folk.setWorkStatus(Component.empty());
        }
    }
}
