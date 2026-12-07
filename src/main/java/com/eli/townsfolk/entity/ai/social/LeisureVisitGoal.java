package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.entity.Hobby;
import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.venue.BouncerWorkGoal;
import com.eli.townsfolk.entity.ai.venue.TableCompany;
import com.eli.townsfolk.entity.ai.venue.VenueBehavior;
import com.eli.townsfolk.entity.ai.venue.VenueDisputes;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Celebrations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.ResidentHabits;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.hospitality.Hospitality;
import com.eli.townsfolk.village.hospitality.LeisurePlaces;
import com.eli.townsfolk.village.hospitality.VenueInterior;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.work.ResidentRoutine;
import com.eli.townsfolk.village.work.Schedule;
import com.eli.townsfolk.village.work.WorkState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;

/** Takes a resident to an available recreation venue during free time. */
public final class LeisureVisitGoal extends TownsfolkGoal {
    private record Choice(Building building, double score) {}

    private Building venue;
    private Building invitation;
    private Village town;
    private LeisurePlaces.Place place;
    private Path firstRoute;
    private long retryAt, renewAt, talkAt, orderAt, exitDeadline;

    // A failed search is local to this guest and starting area. A busy tick is never a failure.
    private record Miss(BlockPos from, long until) {}

    private final java.util.Map<Building, Miss> misses = new java.util.WeakHashMap<>();
    private long refusedDay = Long.MIN_VALUE;
    private int stay, sipTimer;
    private boolean settled, leaving, wasTalking;

    public LeisureVisitGoal(TownsfolkEntity folk) {
        super(folk);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean free() {
        if (town == null
                || phase() == Schedule.Activity.WORK
                || folk.isJailed()
                || folk.isUnderArrest()
                || folk.isSleeping()
                || folk.isIll()
                || folk.isHungry() && (invitation == null || ResidentRoutine.criticalHunger(folk))
                || Hospital.onLeave(folk)
                || folk.isLeaving()
                || folk.isWanted()
                || folk.getTradingPlayer() != null
                || ResidentRoutine.goHome(folk)
                || VenueBehavior.needsRest(folk)) return false;
        if (invitation == null
                && folk.getProfession().isResidentRole()
                && Events.current(folk) != null) return false;
        if (ResidentRoutine.dayOff(folk)) return isEvening();
        return switch (folk.getProfession()) {
            case GUARD, BARD, DANCER, TAVERN_KEEPER, BOUNCER, BATH_ATTENDANT -> false;
            default -> invitation != null || phase() == Schedule.Activity.BREAK || isEvening();
        };
    }

    private boolean familyOuting() {
        if (Math.floorMod(level().getDayTime(), 24000L) >= 13000) return false;
        if (folk.isChild()) return true;
        for (var id : folk.getChildren()) {
            if (folk.lookup(id) instanceof TownsfolkEntity child
                    && child.isChild()
                    && !child.isSleeping()
                    && !child.isIll()
                    && !child.isJailed()
                    && !child.isHungry()) return true;
        }
        return false;
    }

    /** Social ties can outweigh distance, but never override a price, curfew or ban. */
    private double score(Building b, boolean family) {
        var type = b.type;
        int people = LeisurePlaces.occupied(level(), b);
        int score = LeisurePlaces.company(folk, b);
        if (ResidentHabits.regular(folk, b)) score += 21;
        if (folk.getFavouritePlace() != null && b.contains(folk.getFavouritePlace())) score += 15;
        if (type.isVenue()) {
            score += Hospitality.attraction(level(), town, b, folk);
            if (family && type == BuildingType.FAMILY_INN) score += 75;
            int money = folk.spendable();
            if (!folk.isChild()) {
                if (money < 2 * Economy.EMERALD) score -= 25;
                if (type == BuildingType.PUB && money < 5 * Economy.EMERALD) score += 16;
                if (type == BuildingType.WINE_HOUSE)
                    score += money >= 8 * Economy.EMERALD ? 20 : -10;
                if (ResidentHabits.thrift(folk) >= 70) score -= b.venuePolicy.markup() / 2;
            }
            if (folk.getHobby() == Hobby.MUSIC && b.venuePolicy.events()) score += 14;
            if (folk.getPersonality() == Personality.DEVOUT && !b.venuePolicy.alcohol())
                score += 16;
        } else {
            score += 40;
            if (folk.getPersonality() == Personality.THRIFTY
                    || folk.getPersonality() == Personality.SHY) score += 20;
            if (type == BuildingType.PARK && folk.getHobby() == Hobby.WALKING) score += 16;
            if (type == BuildingType.PARK && folk.getProfession() == Profession.PENSIONER)
                score += 20;
        }
        score += Math.round(Math.min(people, 8) * folk.getPersonality().sociability * 7);
        return score
                - Math.sqrt(b.center().distSqr(folk.blockPosition()))
                        * (.6 - ResidentHabits.travel(folk) * .005);
    }

    @Override
    public boolean canUse() {
        long now = level().getGameTime();
        if (now < retryAt) return false;
        retryAt = now + 80 + Math.floorMod(folk.getId(), 31);
        town =
                folk.getProfession().isResidentRole()
                        ? village()
                        : VillageManager.get(level()).byId(folk.getVisitVillageId());
        invitation = town == null ? null : Celebrations.invitation(folk);
        if (!free()) return false;
        boolean family = familyOuting();
        var choices = new ArrayList<Choice>();
        int variety = 12;
        for (var type : ResidentRoutine.leisureOrder(folk, town)) {
            if (type.isVenue() && !ResidentRoutine.venueOpen(level().getDayTime(), town, type))
                continue;
            for (Building candidate : town.buildingsOf(type)) {
                if (candidate.type.enclosed && !candidate.enclosed
                        || type == BuildingType.BATHHOUSE
                                && !ProfessionBuildings.equipped(level(), candidate)) continue;
                if (type.isVenue() && !VenueBehavior.canServe(folk, candidate)) continue;
                if (invitation != null
                        && candidate != invitation
                        && (folk.isHungry()
                                || !isEvening() && phase() != Schedule.Activity.BREAK
                                || Events.current(folk) != null)) continue;
                choices.add(
                        new Choice(
                                candidate,
                                candidate == invitation
                                        ? Double.MAX_VALUE
                                        : score(candidate, family) + variety));
            }
            variety -= 4;
        }
        choices.sort(Comparator.comparingDouble(Choice::score).reversed());
        for (Choice choice : choices) {
            var candidate = choice.building();
            Miss previous = misses.get(candidate);
            if (previous != null
                    && previous.until > now
                    && previous.from.distSqr(folk.blockPosition()) < 36) continue;
            // A live menu can involve several stock chests. Check it lazily, in preference order.
            if (candidate.type.isVenue() && !Hospitality.available(level(), town, candidate, folk))
                continue;
            if (candidate.type.isVenue() && !spaceForGuest(candidate)) {
                long today = Calendar.day(level());
                if (refusedDay != today) {
                    candidate.tavern.refused(level());
                    refusedDay = today;
                }
                continue;
            }
            if (!NavigationTargets.maySearch(folk)) {
                retryAt = now + 8 + Math.floorMod(folk.getId(), 17);
                break;
            }
            place = LeisurePlaces.choose(folk, candidate);
            if (place != null) {
                misses.remove(candidate);
                venue = candidate;
                return true;
            }
            if (NavigationTargets.deferred(folk)) {
                retryAt = now + 8 + Math.floorMod(folk.getId(), 17);
                break;
            }
            // Distribute alternate venues over ticks rather than rescanning the entire town.
            int wait = candidate == invitation ? 60 : 160 + Math.floorMod(folk.getId(), 61);
            misses.put(candidate, new Miss(folk.blockPosition(), now + wait));
            retryAt = now + 10 + Math.floorMod(folk.getId(), 13);
            break;
        }
        return false;
    }

    private boolean spaceForGuest(Building b) {
        int held = invitation == b ? 0 : Celebrations.expected(level(), town, b);
        return LeisurePlaces.occupied(level(), b) + held < LeisurePlaces.capacity(level(), b);
    }

    @Override
    public void start() {
        startTrip();
        SitGoal.standUp(folk);
        settled = leaving = wasTalking = false;
        if (!LeisurePlaces.reserve(folk, venue, place)) {
            stay = 0;
            return;
        }
        stay =
                venue.type.isVenue() && isEvening()
                        ? 1300 + folk.getRandom().nextInt(1300)
                        : 700 + folk.getRandom().nextInt(500);
        renewAt = level().getGameTime() + 40;
        if (place.chair()) folk.setClaimedSeat(place.pos());
        folk.setWorkStatus(Text.t("village.leisure.visit", venue.type.displayName));
        firstRoute = place.route();
        if (firstRoute != null && !continueTrip(this::approach)) stay = 0;
    }

    private boolean approach() {
        Path path = firstRoute;
        firstRoute = null;
        if (path == null) {
            if (!place.chair()) path = roadNavigation().planInteraction(Set.of(place.pos()));
            else
                path =
                        NavigationTargets.interactionPath(
                                folk,
                                place.pos(),
                                venue,
                                1.5,
                                p ->
                                        !venue.type.enclosed
                                                || VenueInterior.floor(level(), venue).contains(p));
        }
        return path != null && roadNavigation().followInteraction(path, .59);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (stay <= 0
                || phase() == Schedule.Activity.WORK
                || town.buildings.get(venue.framePos.asLong()) != venue) return false;
        if (leaving)
            return level().getGameTime() < exitDeadline
                    && !folk.isUnderArrest()
                    && !folk.isJailed()
                    && !folk.isSleeping()
                    && folk.getTradingPlayer() == null;
        return free()
                && (!venue.type.isVenue()
                        || ResidentRoutine.venueOpen(level().getDayTime(), town, venue.type)
                                && (!folk.isChild() || VenueBehavior.canServe(folk, venue)));
    }

    @Override
    public void tick() {
        if (stay <= 0) return;
        long now = level().getGameTime();
        if (leaving) {
            exit();
            return;
        }
        if (now >= renewAt) {
            renewAt = now + 40;
            Building next = Celebrations.invitation(folk);
            if (next != invitation
                    && next != null
                    && next != venue
                    && VenueBehavior.canServe(folk, next)
                    && Hospitality.available(level(), town, next, folk)) {
                settled = false;
                stay = 0;
                return;
            }
            // Sponsorship ends at checkout. The party itself continues until the guest leaves.
            if (invitation != venue || !venue.venuePolicy.events()) invitation = next;
            if (folk.isChild()
                    && !venue.type.isVenue()
                    && town.buildingsOf(BuildingType.FAMILY_INN).stream()
                            .anyMatch(
                                    b ->
                                            VenueBehavior.canServe(folk, b)
                                                    && spaceForGuest(b)
                                                    && Hospitality.available(
                                                            level(), town, b, folk))) {
                settled = false;
                stay = 0;
                return;
            }
            if (venue.type == BuildingType.BATHHOUSE
                            && !ProfessionBuildings.equipped(level(), venue)
                    || !LeisurePlaces.reserve(folk, venue, place)) {
                stay = 0;
                folk.setBathing(false);
                return;
            }
        }
        boolean seated =
                place.chair()
                        && folk.getVehicle() instanceof SeatEntity
                        && place.pos().equals(folk.getClaimedSeat());
        var location = seated ? place.pos() : folk.blockPosition();
        boolean arrived =
                venue.ownsPointsAt(location)
                        && (!venue.type.enclosed
                                || VenueInterior.floor(level(), venue).contains(location))
                        && (place.chair()
                                ? (seated
                                                || NavigationTargets.atInteraction(
                                                        folk, place.pos(), venue, 1.5))
                                        && SitGoal.settle(
                                                folk,
                                                place.pos(),
                                                sipTimer > 0
                                                        ? TownsfolkEntity.Action.DRINK
                                                        : TownsfolkEntity.Action.SIT)
                                : place.pos().equals(location));
        if (!arrived) {
            folk.setBathing(false);
            if (settled) {
                settled = false;
                TableCompany.leave(folk);
                if (venue.type.isVenue()) Hospitality.leave(folk);
                startTrip();
            }
            if (!continueTrip(this::approach)) stay = 0;
            return;
        }
        if (!settled) {
            settled = true;
            folk.setBathing(venue.type == BuildingType.BATHHOUSE);
            if (venue.type == BuildingType.BATHHOUSE)
                town.economy.services.bathe(level(), venue, folk);
            ResidentHabits.visited(folk, venue);
            roadNavigation().stop();
            folk.workState = WorkState.REST;
            orderAt = now;
            talkAt = now + 20;
        }
        if (venue.type.isVenue()) {
            if (VenueDisputes.banned(folk, venue)) {
                if (!BouncerWorkGoal.approaching(venue, folk)) beginExit();
                return;
            }
            if (now >= orderAt) {
                orderAt = now + 40;
                if (VenueBehavior.canServe(folk, venue)) Hospitality.arrive(level(), venue, folk);
            }
            drink();
            if (VenueBehavior.needsRest(folk)) {
                boolean home = folk.isResident() && folk.getHomeBed() != null && isEvening();
                BouncerWorkGoal.call(
                        level(),
                        venue,
                        folk,
                        home ? BouncerWorkGoal.Response.HOME : BouncerWorkGoal.Response.EXIT);
                if (home) stay = 0;
                else beginExit();
                return;
            }
        }
        if (--stay % 200 == 0 && VenueBehavior.intoxication(folk) < 51) {
            folk.addHappiness(2);
            level().sendParticles(
                            ParticleTypes.HAPPY_VILLAGER,
                            folk.getX(),
                            folk.getY() + 1.5,
                            folk.getZ(),
                            2,
                            .3,
                            .3,
                            .3,
                            0);
        }
        if (now >= talkAt && folk.canStartChat() && sipTimer == 0) {
            talkAt = now + 120;
            converse();
        }
        if (folk.isChatting()) {
            wasTalking = true;
            TableCompany.gesture(folk);
        } else if (wasTalking) {
            wasTalking = false;
            folk.setWorkStatus(Text.t("village.leisure.visit", venue.type.displayName));
            folk.workState = WorkState.REST;
        }
    }

    private void converse() {
        var other =
                level()
                        .getEntitiesOfClass(
                                TownsfolkEntity.class,
                                folk.getBoundingBox().inflate(5),
                                peer ->
                                        peer != folk
                                                && peer.canStartChat()
                                                && peer.getAction() != TownsfolkEntity.Action.DRINK
                                                && LeisurePlaces.booked(
                                                        level(), venue, peer.getUUID())
                                                && venue.ownsPointsAt(Hospitality.place(peer))
                                                && (!venue.type.enclosed
                                                        || VenueInterior.floor(level(), venue)
                                                                .contains(Hospitality.place(peer)))
                                                && SocialiseGoal.together(folk, peer, 5)
                                                && SocialiseGoal.free(peer)
                                                && (folk.isChild() == peer.isChild()
                                                        || folk.isRelatedTo(peer)))
                        .stream()
                        .max(
                                Comparator.comparingInt(
                                        peer ->
                                                folk.friendship(peer.getUUID())
                                                        + folk.grudge(peer.getUUID())
                                                        + (folk.isRelatedTo(peer) ? 25 : 0)))
                        .orElse(null);
        if (other == null) return;
        folk.setChat(other.getUUID(), 100);
        other.setChat(folk.getUUID(), 100);
        folk.getLookControl().setLookAt(other, 30, 25);
        other.getLookControl().setLookAt(folk, 30, 25);
        if (VenueDisputes.argue(level(), town, venue, folk, other)) {
            venue.tavern.conflict(level());
            return;
        }
        folk.addFriendship(other.getUUID(), 2);
        other.addFriendship(folk.getUUID(), 2);
        town.meetings.invite(level(), folk, other);
        folk.addHappiness(2);
        other.addHappiness(2);
        if (venue.type.isVenue()) TableCompany.enjoy(level(), town, venue, folk, other);
    }

    private void drink() {
        if (sipTimer > 0) {
            if (--sipTimer % 40 == 0) playSound(SoundEvents.GENERIC_DRINK, .5F, 1F);
            if (sipTimer == 0 && !place.chair()) folk.setAction(TownsfolkEntity.Action.IDLE);
            return;
        }
        ItemStack drink = Hospitality.takeOrder(folk);
        if (drink.isEmpty()) return;
        VenueBehavior.consume(folk, drink);
        ItemStack empty = DrinkProduction.emptyVessel(drink);
        if (!empty.isEmpty()) {
            var keeper =
                    level()
                            .getEntitiesOfClass(
                                    TownsfolkEntity.class,
                                    folk.getBoundingBox().inflate(3),
                                    resident ->
                                            resident.getProfession() == Profession.TAVERN_KEEPER
                                                    && Shops.isKeeperOf(town, venue, resident)
                                                    && venue.contains(resident.blockPosition())
                                                    && resident.hasLineOfSight(folk))
                            .stream()
                            .findFirst();
            if (keeper.isPresent()) WorkSupplies.product(keeper.get(), venue, empty);
            else {
                ItemStack rest = folk.addToInventory(empty);
                if (!rest.isEmpty()) folk.spawnAtLocation(rest);
            }
        }
        sipTimer = 160;
        folk.setAction(TownsfolkEntity.Action.DRINK);
    }

    private void beginExit() {
        leaving = true;
        exitDeadline = level().getGameTime() + 240;
        release();
        startTrip();
        folk.setWorkStatus(Text.t("village.leisure.leaving"));
    }

    private void exit() {
        if (!VenueInterior.floor(level(), venue).contains(folk.blockPosition())
                && venue.entrances().stream()
                        .noneMatch(e -> e.pos().equals(folk.blockPosition()))) {
            stay = 0;
            return;
        }
        if (!continueTrip(
                () -> {
                    var targets = new java.util.HashSet<BlockPos>();
                    for (var entry : venue.entrances()) targets.add(entry.outside());
                    var route = roadNavigation().planInteraction(targets);
                    return route != null && roadNavigation().followInteraction(route, .65);
                })) stay = 0;
    }

    private void release() {
        folk.setBathing(false);
        if (settled || wasTalking) TableCompany.leave(folk);
        if (venue != null && venue.type.isVenue()) Hospitality.leave(folk);
        if (venue != null && place != null) LeisurePlaces.release(folk, venue, place);
        SitGoal.standUp(folk);
        roadNavigation().stop();
    }

    @Override
    public void stop() {
        release();
        folk.setWorkStatus(Component.empty());
        place = null;
        venue = null;
        firstRoute = null;
        sipTimer = 0;
        retryAt = level().getGameTime() + (settled ? 300 : 80);
    }
}
