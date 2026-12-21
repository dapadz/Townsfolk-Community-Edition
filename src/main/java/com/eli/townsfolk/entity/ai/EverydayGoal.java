package com.eli.townsfolk.entity.ai;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.entity.ai.social.AttendSchoolGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Path;

/** Small, interruptible trips. No inventory mutations until the actual encounter. */
public final class EverydayGoal extends TownsfolkGoal {
    private enum Scene {
        SCHOOL,
        COMMUTE,
        SHELTER,
        FEED,
        YIELD
    }

    private Scene scene;
    private BlockPos target;
    private Building site;
    private TownsfolkEntity peer;
    private Animal animal;
    private long next, until;
    private final boolean traffic;
    private Component status;
    private Path first;

    public EverydayGoal(TownsfolkEntity folk, boolean traffic) {
        super(folk);
        this.traffic = traffic;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        return phase().isSocial()
                && !folk.isPassenger()
                && !folk.isSleeping()
                && !folk.isIll()
                && !folk.isUnderArrest()
                && !folk.isJailed()
                && !folk.isAttending()
                && !folk.isChatting()
                && !folk.isSworn()
                && !folk.isWorking()
                && folk.getTradingPlayer() == null
                && !folk.isHungry()
                && !folk.services.onDelivery
                && village() != null
                && !ResidentRoutine.goHome(folk)
                && !ResidentRoutine.essentialDuty(folk);
    }

    private boolean once(String key) {
        var tag = folk.getPersistentData();
        return !tag.contains(key) || tag.getLong(key) < Calendar.day(level());
    }

    private boolean safe(BlockPos p) {
        if (!LoadedChunks.contains(level(), p)
                || !level().getFluidState(p).isEmpty()
                || level().getBlockState(p).getBlock() instanceof DoorBlock
                || level().getBlockState(p).getBlock() instanceof FenceGateBlock) return false;
        var stand = Passages.stand(level(), p, folk.getBbWidth(), folk.getBbHeight());
        if (stand == null || !BlockPos.containing(stand).equals(p)) return false;
        var owner = village().buildingAt(p);
        if (owner != null
                && (owner.type.isHousing()
                        || owner.type == BuildingType.JAIL
                        || owner.type == BuildingType.HOSPITAL)) return false;
        return level().noCollision(
                        folk, folk.getBoundingBox().move(stand.subtract(folk.position())));
    }

    private boolean plan(Scene event, BlockPos pos, int duration) {
        scene = event;
        target = pos.immutable();
        until = level().getGameTime() + duration;
        return true;
    }

    private boolean stepAside() {
        if (folk.getProfession() == Profession.COURIER || VillageMeetingPlace.inPassage(folk))
            return false;
        for (var driver :
                level().getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(5, 1, 5),
                                p ->
                                        p.getProfession() == Profession.COURIER
                                                && p.services.onDelivery
                                                && p.isPassenger())) {
            var vehicle = driver.getVehicle();
            if (vehicle == null) continue;
            var direction = vehicle.getDirection();
            var across = direction.getClockWise();
            var relative = folk.position().subtract(vehicle.position());
            if (relative.x * direction.getStepX() + relative.z * direction.getStepZ() < .1
                    || Math.abs(relative.x * across.getStepX() + relative.z * across.getStepZ())
                            > 1.2) continue;
            for (var side : new Direction[] {across, across.getOpposite()}) {
                var point = folk.blockPosition().relative(side, 2);
                if (!safe(point) || !safe(point.relative(side.getOpposite()))) continue;
                first = roadNavigation().planInteraction(Set.of(point));
                if (first != null) return plan(Scene.YIELD, point, 34);
            }
        }
        return false;
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < next) return false;
        next = now + (traffic ? 24 : 70) + Math.floorMod(folk.getId(), 11);
        if (!free()) return false;
        site = null;
        animal = null;
        peer = null;
        first = null;
        if (traffic)
            return village().countProfession(Profession.COURIER) > 0
                    && !folk.activeGoal(EatGoal.class)
                    && stepAside();
        var town = village();
        if (Events.current(folk) != null || Celebrations.invitation(folk) != null) return false;
        int time = Math.floorMod(level().getDayTime(), 24000);
        if (time < town.workStart && !folk.isChild()) {
            if (time < 800 && once("townsfolk:school_walk")) {
                for (var child :
                        level().getEntitiesOfClass(
                                        TownsfolkEntity.class,
                                        folk.getBoundingBox().inflate(10, 3, 10),
                                        c ->
                                                c.isChild()
                                                        && c.getVillage() == town
                                                        && c.activeGoal(AttendSchoolGoal.class)
                                                        && town.historyFamily.sameHousehold(
                                                                folk.getUUID(), c.getUUID()))) {
                    var school = town.nearest(BuildingType.SCHOOL, child.blockPosition());
                    if (school != null && !school.contains(child.blockPosition())) {
                        peer = child;
                        site = school;
                        return plan(
                                Scene.SCHOOL,
                                child.blockPosition(),
                                Math.min(540, town.workStart - time));
                    }
                }
            }
            var assignment = town.farms.get(folk.getUUID());
            site = assignment == null ? null : town.buildings.get(assignment.building());
            if (site != null
                    && !ResidentRoutine.dayOff(folk)
                    && !site.contains(folk.blockPosition())
                    && !site.type.isVenue()
                    && folk.getProfession().isWorker()
                    && time >= town.workStart - ResidentHabits.lead(folk, site)
                    && once("townsfolk:commute"))
                return plan(Scene.COMMUTE, site.insidePos(), town.workStart - time);
        }
        if (level().isRainingAt(folk.blockPosition())) {
            for (var p : BlockPos.withinManhattan(folk.blockPosition(), 5, 1, 5)) {
                if (!LoadedChunks.contains(level(), p)
                        || level().canSeeSky(p)
                        || !safe(p)
                        || level().isRainingAt(p)) continue;
                first = roadNavigation().planInteraction(Set.of(p.immutable()));
                if (first != null) return plan(Scene.SHELTER, p, 180);
                break;
            }
        }
        if (folk.getProfession() == Profession.PENSIONER
                && once("townsfolk:animal_visit")
                && time < 10000) {
            for (var a :
                    level().getEntitiesOfClass(
                                    Animal.class,
                                    folk.getBoundingBox().inflate(10, 2, 10),
                                    a ->
                                            a.isAlive()
                                                    && !a.isInLove()
                                                    && !a.isBaby()
                                                    && !AnimalCare.fed(level(), a)
                                                    && folk.inventoryHas(
                                                            item -> ration(a, item)))) {
                animal = a;
                return plan(Scene.FEED, a.blockPosition(), 200);
            }
        }
        return false;
    }

    private static boolean ration(Animal a, ItemStack stack) {
        return !ModComponents.isMarked(stack)
                && !HouseholdStorage.forRestock(stack)
                && a.isFood(stack);
    }

    @Override
    public void start() {
        startTrip();
        status =
                scene == Scene.SCHOOL
                        ? Text.t("village.lodging.school", peer.getFolkName())
                        : Text.t(
                                "village.lodging."
                                        + scene.name().toLowerCase(java.util.Locale.ROOT));
        folk.setWorkStatus(status);
        if (scene == Scene.SCHOOL || scene == Scene.COMMUTE)
            folk.getPersistentData()
                    .putLong(
                            scene == Scene.SCHOOL ? "townsfolk:school_walk" : "townsfolk:commute",
                            Calendar.day(level()));
    }

    @Override
    public boolean canContinueToUse() {
        return target != null
                && level().getGameTime() < until
                && free()
                && (site == null || village().buildings.get(site.framePos.asLong()) == site)
                && (traffic || Events.current(folk) == null)
                && (scene != Scene.SHELTER || level().isRaining());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        // The selector can tick a finished trip once more before checking canContinueToUse().
        if (target == null) return;
        if (scene == Scene.SCHOOL) {
            if (!peer.isAlive()
                    || peer.isRemoved()
                    || !peer.activeGoal(AttendSchoolGoal.class)
                    || site.contains(peer.blockPosition())
                    || peer.distanceToSqr(folk) > 225) {
                target = null;
                return;
            }
            target = peer.blockPosition();
            if (folk.distanceToSqr(peer) < 6.25 && folk.hasLineOfSight(peer)) {
                nav().stop();
                folk.getLookControl().setLookAt(peer, 30, 25);
                return;
            }
        } else if (scene == Scene.FEED) {
            if (!animal.isAlive()
                    || animal.isRemoved()
                    || animal.isInLove()
                    || AnimalCare.fed(level(), animal)) {
                target = null;
                return;
            }
            target = animal.blockPosition();
            if (folk.distanceToSqr(animal) < 6.25 && folk.hasLineOfSight(animal)) {
                var food = folk.takeFromInventory(s -> ration(animal, s), 1);
                if (!food.isEmpty()) {
                    AnimalCare.markFed(level(), animal);
                    folk.getPersistentData()
                            .putLong("townsfolk:animal_visit", Calendar.day(level()));
                    folk.getLookControl().setLookAt(animal, 30, 25);
                    folk.swing(InteractionHand.MAIN_HAND);
                    folk.addHappiness(2);
                    level().sendParticles(
                                    net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                                    animal.getX(),
                                    animal.getEyeY(),
                                    animal.getZ(),
                                    3,
                                    .2,
                                    .1,
                                    .2,
                                    0);
                }
                target = null;
                return;
            }
        } else if (scene == Scene.COMMUTE && site.contains(folk.blockPosition())
                || target.equals(folk.blockPosition())) {
            nav().stop();
            if (scene == Scene.COMMUTE) target = null;
            return;
        }
        if (!continueTrip(
                () -> {
                    if (first != null) {
                        Path path = first;
                        first = null;
                        return roadNavigation()
                                .followInteraction(path, scene == Scene.YIELD ? .85 : .65);
                    }
                    if (scene == Scene.COMMUTE) return walkInto(site, .58);
                    if (scene == Scene.SCHOOL || scene == Scene.FEED)
                        return approachForTrip(target, null, 1.8, .63);
                    var path = roadNavigation().planInteraction(Set.of(target));
                    return path != null && roadNavigation().followInteraction(path, .65);
                })) target = null;
    }

    @Override
    public void stop() {
        nav().stop();
        if (folk.getWorkStatus().equals(status)) folk.setWorkStatus(Component.empty());
        target = null;
        animal = null;
        peer = null;
    }

    /** Passing friends wave without stopping either route or reserving movement. */
    public static void greet(TownsfolkEntity person) {
        if (person.level() instanceof ServerLevel server
                && !person.isNoAi()
                && person.getVillage() != null
                && person.getVillage().meetings.introduce(server, person)) return;
        if (!(person.level() instanceof ServerLevel level)
                || person.isNoAi()
                || person.isPassenger()
                || person.isWorking()
                || person.isSleeping()
                || person.isChatting()
                || person.isUnderArrest()
                || person.isJailed()
                || person.services.onDelivery
                || person.isAttending()
                || person.getNavigation().isDone()
                || person.getRandom().nextInt(100) > ResidentHabits.sociability(person)) return;
        for (var peer :
                level.getEntitiesOfClass(
                        TownsfolkEntity.class,
                        person.getBoundingBox().inflate(4, 1, 4),
                        p ->
                                p != person
                                        && p.isAlive()
                                        && !p.isSleeping()
                                        && !p.isWorking()
                                        && !p.isPassenger()
                                        && !p.isChatting()
                                        && !p.isJailed()
                                        && !p.isUnderArrest()
                                        && person.friendship(p.getUUID()) >= 8
                                        && person.hasLineOfSight(p))) {
            person.getLookControl().setLookAt(peer, 30, 20);
            person.swing(InteractionHand.MAIN_HAND);
            if (peer.friendship(person.getUUID()) >= 8) peer.swing(InteractionHand.MAIN_HAND);
            break;
        }
    }
}
