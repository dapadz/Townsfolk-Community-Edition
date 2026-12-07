package com.eli.townsfolk.entity.ai.social;

import com.eli.townsfolk.block.MarketStallBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.EatGoal;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.TownsfolkGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageMeetingPlace;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal.Flag;
import org.jspecify.annotations.Nullable;

/** Moves participants into place for shared ceremonies and celebrations. */
public final class GatherForEventGoal extends TownsfolkGoal {
    private final boolean ownWeddingOnly;
    private long nextWeddingRoute;
    private Events.@Nullable Event event;
    private @Nullable BlockPos spot;
    private @Nullable BlockPos chair;
    private @Nullable BlockPos facing;
    private @Nullable BlockPos memorial;
    private @Nullable Building chapel;
    private boolean farewell, leftFlowers;
    private @Nullable Building room;
    private boolean officiating;
    private boolean keepingStall;
    private @Nullable BlockPos stall;
    private @Nullable BlockPos browsing;
    private int retry;
    private int ticks;
    private boolean festive;
    private final FestivalActivities activities = new FestivalActivities();
    private final MarketStallService stallService = new MarketStallService();

    public GatherForEventGoal(TownsfolkEntity resident) {
        this(resident, false);
    }

    /** The couple may interrupt regular activities. Invitations use ordinary gathering priority. */
    public GatherForEventGoal(TownsfolkEntity resident, boolean ownWeddingOnly) {
        super(resident);
        this.ownWeddingOnly = ownWeddingOnly;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /**
     * Eating from the pack takes priority even when a celebration begins during lunch. The last
     * serving may already have left the pack and be in the resident's hand.
     */
    private boolean eatingFirst() {
        return folk.isHungry()
                && (folk.getAction() == TownsfolkEntity.Action.EAT
                        || folk.inventoryHas(EatGoal::carriedMeal));
    }

    @Override
    public boolean canUse() {
        if (this.retry-- > 0) {
            return false;
        }

        this.retry = ownWeddingOnly ? 10 : 40;
        if (ownWeddingOnly) {
            Village village = this.village();
            if (village == null
                    || village.weddingDay < 0
                    || !Events.ownWedding(village, folk.getUUID(), Calendar.day(level())))
                return false;
        }
        if (eatingFirst()) return false;
        if (!this.folk.isSleeping()
                && this.folk.getHunger() >= (ownWeddingOnly ? 12 : 20)
                && !this.folk.isJailed()
                && !this.folk.isUnderArrest()) {
            if (this.level() instanceof ServerLevel worldLevel) {
                Village town = this.village();
                if (town == null) {
                    return false;
                }

                Events.Event event = Events.current(this.folk);
                if (event == null) {
                    return false;
                }
                boolean toAltar =
                        event.kind == Events.Kind.WEDDING
                                && Events.ownWedding(
                                        town, folk.getUUID(), Calendar.day(worldLevel));
                if (toAltar != ownWeddingOnly) return false;

                this.room = null;
                this.chair = null;
                this.facing = null;
                this.officiating = false;
                this.keepingStall = false;
                this.stall = null;
                this.browsing = null;
                this.spot =
                        event.at != null ? event.at : town.gatheringPoint(worldLevel, event.where);
                memorial = null;
                chapel = null;
                leftFlowers = false;
                farewell = false;
                if (event.where == Calendar.Gathering.GRAVEYARD) {
                    memorial = town.parish.address(folk, event.kind == Events.Kind.FUNERAL);
                    var church = VillageMeetingPlace.weddingChurch(town);
                    if (event.kind == Events.Kind.FUNERAL
                            && church != null
                            && (memorial == null || atService(event))) {
                        farewell = true;
                        chapel = church;
                        this.spot =
                                town.parish.leads(folk)
                                        ? church.pulpitPos(level())
                                        : church.frontPos(level());
                        this.facing = church.lecternPos(level());
                    } else if (memorial != null) {
                        this.spot = town.parish.visitorSpot(level(), memorial, folk);
                        this.facing = memorial;
                    }
                }
                if (this.spot == null) {
                    this.retry = 600;
                    return false;
                }

                if (event.kind == Events.Kind.BIRTHDAY && event.at != null) {
                    Building room = town.buildingAt(event.at);
                    if (room != null && room.enclosed && room.contains(event.at)) {
                        this.room = room;
                    }
                }

                if (event.kind == Events.Kind.MARKET
                        || event.kind == Events.Kind.FESTIVAL
                                && Market.hasTents(Calendar.day(worldLevel))) {
                    this.stall = Market.stallOf(town, this.folk);
                    if (this.stall != null) {
                        BlockPos behind = Market.keeperSpot(worldLevel, this.stall);
                        if (behind == null) return false;
                        this.spot = behind;
                        this.facing =
                                MarketStallBlock.customerSpot(
                                        worldLevel.getBlockState(this.stall), this.stall);
                        this.keepingStall = true;
                    } else if (event.where == Calendar.Gathering.BELL
                            || visitAfterService(event, town)) {
                        BlockPos tent = Market.busiestStall(town, this.folk.getRandom());
                        if (tent != null && Market.stocked(worldLevel, tent)) {
                            this.browsing = tent;
                            this.spot =
                                    MarketStallBlock.customerSpot(
                                            worldLevel.getBlockState(tent), tent);
                        }
                    }
                }

                if (!this.keepingStall
                        && this.browsing == null
                        && event.where == Calendar.Gathering.CHURCH) {
                    Building church =
                            event.kind == Events.Kind.WEDDING
                                    ? VillageMeetingPlace.weddingChurch(town)
                                    : town.nearest(BuildingType.CHURCH, this.folk.blockPosition());
                    if (church != null) {
                        this.room = church;
                        BlockPos facing = church.frontPos(this.level());
                        if (toAltar) {
                            this.spot = facing;
                            this.facing = church.lecternPos(this.level());
                        } else if (this.folk.getProfession() == Profession.PRIEST) {
                            this.officiating = true;
                            this.spot = church.pulpitPos(this.level());
                            BlockPos pos = church.lecternPos(this.level());
                            this.facing = pos != null ? pos : church.insidePos();
                        } else {
                            this.spot = church.center();
                            this.facing = facing;
                            this.chair = SitGoal.freeChair(this.folk, church);
                        }
                    }
                }

                this.festive =
                        this.room == null
                                && !this.keepingStall
                                && switch (event.kind) {
                                    case FESTIVAL ->
                                            Calendar.festivalOn(Calendar.day(this.level()))
                                                    != Calendar.Festival.ALL_SOULS;
                                    case BIRTHDAY, MARKET -> true;
                                    default -> false;
                                };
                if (event.kind == Events.Kind.JUDGEMENT) {
                    this.facing = this.spot;
                    BlockPos nearby = FestivalActivities.groundNear(level(), folk, spot, 5);
                    if (nearby != null) this.spot = nearby;
                } else if (memorial == null
                        && !toAltar
                        && this.chair == null
                        && this.room == null
                        && !this.keepingStall
                        && event.kind != Events.Kind.FUNERAL
                        && !this.festive) {
                    this.chair = SitGoal.freeChairNearby(this.folk, 10, this.spot);
                }

                this.event = event;
                return true;
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    // Stagger departures for the Christmas market. The priest stays at the church.
    private boolean visitAfterService(Events.Event event, Village village) {
        if (event.kind != Events.Kind.FESTIVAL
                || event.where != Calendar.Gathering.CHURCH
                || village.marketKeepers.isEmpty()
                || folk.getProfession() == Profession.PRIEST
                || Calendar.festivalOn(Calendar.day(level())) != Calendar.Festival.CHRISTMAS)
            return false;
        int share = 50 + Math.floorMod(folk.getUUID().hashCode(), 25);
        long time = Math.floorMod(level().getDayTime(), 24000L);
        return time >= event.start + (event.end - event.start) * share / 100;
    }

    private boolean atService(Events.Event ritual) {
        int part =
                folk.getProfession() == Profession.PRIEST
                        ? 30
                        : 32 + Math.floorMod(folk.getUUID().hashCode(), 10);
        return Math.floorMod(level().getDayTime(), 24000L)
                < ritual.start + (ritual.end - ritual.start) * part / 100;
    }

    private void remembrance() {
        var village = village();
        if (village == null) {
            event = null;
            return;
        }
        if (event.kind == Events.Kind.FUNERAL && !leftFlowers && ticks % 50 == 0) {
            BlockPos actual = village.parish.address(folk, true);
            if (actual != null && !actual.equals(memorial)) {
                memorial = actual;
                if (!farewell) {
                    facing = actual;
                    spot = village.parish.visitorSpot(level(), actual, folk);
                    nav().stop();
                }
            }
        }
        if (farewell && memorial != null && !atService(event)) {
            farewell = false;
            chapel = null;
            facing = memorial;
            spot = village.parish.visitorSpot(level(), memorial, folk);
            folk.setWorkStatus(Text.t("village.parish.procession"));
            folk.setAction(TownsfolkEntity.Action.IDLE);
            nav().stop();
            resetStuck();
        }
        if (!isNear(spot, 2.1) || chapel != null && !chapel.ownsPointsAt(folk.blockPosition())) {
            if (ticks % 15 == 0 && (nav().isDone() || checkStuck(80))) {
                if (chapel != null) walkToInteraction(spot, chapel, 2, .52);
                else walkTo(spot, .52);
            }
            return;
        }
        if (!farewell && memorial != null && !NavigationTargets.canInteract(folk, memorial)) {
            if (ticks % 20 == 0 && nav().isDone()) walkToInteraction(memorial, null, 2.8, .52);
            return;
        }
        nav().stop();
        lookAt(facing != null ? facing : spot);
        if (event.kind == Events.Kind.FUNERAL
                && ticks % 15 == 0
                && folk.getAction() != TownsfolkEntity.Action.BLESS
                && village.parish.leads(folk)) {
            folk.setAction(TownsfolkEntity.Action.BLESS);
        }
        if (!farewell
                && memorial != null
                && !leftFlowers
                && ticks % 20 == 0
                && village.parish.tend(level(), memorial, folk, false)) {
            leftFlowers = true;
            folk.setWorkStatus(Text.t("village.parish.parting"));
            level().sendParticles(
                            ParticleTypes.END_ROD,
                            memorial.getX() + .5,
                            memorial.getY() + .8,
                            memorial.getZ() + .5,
                            4,
                            .2,
                            .1,
                            .2,
                            .015);
        }
    }

    @Override
    public boolean canContinueToUse() {
        if (this.event != null
                && this.spot != null
                && !this.folk.isSleeping()
                && this.folk.getHunger() >= 12
                && !eatingFirst()) {
            Events.Event current = Events.current(this.folk);
            if (current == null
                    || current.kind != this.event.kind
                    || current.start != this.event.start) return false;
            if (current.kind == Events.Kind.FESTIVAL || current.kind == Events.Kind.MARKET) {
                Village village = this.village();
                if (village == null
                        || !java.util.Objects.equals(
                                this.stall, Market.stallOf(village, this.folk))) return false;
                if (this.stall != null && !Market.stocked(this.level(), this.stall)) return false;
                if (this.browsing != null && !Market.stocked(this.level(), this.browsing))
                    return false;
                if (this.room != null && visitAfterService(current, village)) return false;
            }
            return true;
        } else {
            return false;
        }
    }

    @Override
    public void start() {
        this.resetStuck();
        this.ticks = 0;
        if (this.event != null) {
            this.folk.setWorkStatus(
                    switch (this.event.kind) {
                        case JUDGEMENT -> Text.t("village.justice.watching");
                        case FESTIVAL ->
                                this.keepingStall
                                        ? Text.t(
                                                "text.townsfolk.gatherforeventgoal.keeping_a_market_stall.0f4c37")
                                        : Text.t(
                                                "text.townsfolk.gatherforeventgoal.at_s.350354",
                                                this.event.title);
                        case BIRTHDAY ->
                                Text.t(
                                        "text.townsfolk.gatherforeventgoal.at_s.350354",
                                        this.event.title);
                        case MARKET ->
                                this.keepingStall
                                        ? Text.t(
                                                "text.townsfolk.gatherforeventgoal.keeping_a_market_stall.0f4c37")
                                        : Text.t(
                                                "text.townsfolk.gatherforeventgoal.at_the_market.ded13a");
                        case FUNERAL ->
                                Text.t("text.townsfolk.gatherforeventgoal.at_the_burial.3dd1ea");
                        case WEDDING ->
                                Text.t("text.townsfolk.gatherforeventgoal.at_the_wedding.7d8d1b");
                        case SERVICE ->
                                this.officiating
                                        ? Text.t(
                                                "text.townsfolk.gatherforeventgoal.taking_the_service.dd0cc3")
                                        : Text.t(
                                                "text.townsfolk.gatherforeventgoal.at_the_service.7cbb03");
                    });
        }

        if (ownWeddingOnly) {
            SitGoal.standUp(folk);
            nav().stop();
            nextWeddingRoute = 0;
            folk.setWorkStatus(Text.t("village.meeting.on_way", event.title));
        } else {
            this.walkTo(this.chair != null ? this.chair : this.spot, 0.62);
        }
    }

    @Override
    public void tick() {
        this.ticks++;
        if (this.spot != null && this.event != null) {
            if (ownWeddingOnly) {
                attendWedding();
                return;
            }
            if (event.kind == Events.Kind.FUNERAL || memorial != null) {
                remembrance();
                return;
            }
            if (this.festive && this.isNear(this.spot, this.partyRadius())) {
                if (this.event.kind == Events.Kind.BIRTHDAY
                        && this.event.isHost(this.folk)
                        && this.ticks % 40 == 0) {
                    BirthdayCakeService.tend(level(), folk, village());
                }

                activities.tick(this, level(), folk, spot, ticks);
                if (this.ticks % 100 == 0) {
                    GatheringEffects.cheer(level(), folk, event.kind);
                }
            } else {
                boolean seated =
                        this.chair != null
                                && SitGoal.tryTakeSeat(
                                        this.folk, this.chair, TownsfolkEntity.Action.SIT);
                boolean arrived =
                        !festive
                                && (seated
                                        || chair == null
                                                && isNear(spot, arrivalRadius(event.kind)));
                if (arrived) {
                    if (!seated) {
                        this.folk.getNavigation().stop();
                    }

                    this.lookAt(this.facing != null ? this.facing : this.spot);
                    if (this.event.kind == Events.Kind.BIRTHDAY
                            && this.event.isHost(this.folk)
                            && this.ticks % 40 == 0) {
                        BirthdayCakeService.tend(level(), folk, village());
                    }

                    if (this.officiating) {
                        this.folk.setAction(TownsfolkEntity.Action.BLESS);
                        if (this.ticks % 300 == 0) {
                            GatheringEffects.preach(level(), folk, room);
                        }
                    }

                    if (this.keepingStall) {
                        stallService.tick(level(), folk, village(), stall, facing, ticks);
                    }

                    if (this.ticks % 100 == 0) {
                        GatheringEffects.cheer(level(), folk, event.kind);
                    }
                } else {
                    if (this.folk.getNavigation().isDone() || this.checkStuck(100)) {
                        if (!this.walkTo(this.chair != null ? this.chair : this.spot, 0.62)
                                || this.stuckTicks > 300) {
                            if (this.chair != null) {
                                this.chair = null;
                                this.resetStuck();
                                this.walkTo(this.spot, 0.62);
                                return;
                            }

                            this.retry = 400;
                            this.event = null;
                        }

                        this.resetStuck();
                    }
                }
            }
        }
    }

    private void attendWedding() {
        Village village = village();
        if (village == null) return;
        boolean bride = folk.getUUID().equals(village.weddingBride);
        UUID other = bride ? village.weddingGroom : village.weddingBride;
        if (other == null) return;
        TownsfolkEntity peer =
                level().getEntity(other) instanceof TownsfolkEntity resident ? resident : null;
        boolean here = VillageMeetingPlace.atAltar(room, spot, folk.blockPosition());
        boolean peerHere =
                peer != null && VillageMeetingPlace.atAltar(room, spot, peer.blockPosition());
        boolean together = here && peerHere && VillageMeetingPlace.togetherAtAltar(folk, peer);
        // If separated by pews or a partition, one waits and the other closes the gap.
        boolean approachPeer = bride && peerHere;
        if (together || here && !approachPeer && nav().isDone()) {
            nav().stop();
            lookAt(together ? peer.blockPosition() : facing != null ? facing : spot);
            if (ticks % 20 == 1)
                folk.setWorkStatus(
                        together
                                ? Text.t("text.townsfolk.gatherforeventgoal.at_the_wedding.7d8d1b")
                                : Text.t(
                                        "village.meeting.wait",
                                        bride
                                                ? village.weddingGroomName
                                                : village.weddingBrideName));
            if (together && ticks % 100 == 0) GatheringEffects.cheer(level(), folk, event.kind);
            return;
        }

        long now = level().getGameTime();
        if (now < nextWeddingRoute
                || (nav().isInProgress() || roadNavigation().finishInteractionApproach())
                        && !checkStuck(80)) return;
        nav().stop();
        BlockPos target = approachPeer ? peer.blockPosition() : spot;
        var path =
                NavigationTargets.interactionPath(
                        folk, target, room, 2.3, p -> VillageMeetingPlace.atAltar(room, spot, p));
        if (path == null && !NavigationTargets.deferred(folk)) {
            // Tall lecterns, raised platforms and pews can occupy every adjacent cell.
            // Search only the actual ceremony area, never a tall church's bounding-box centre.
            var alternatives = new LinkedHashSet<BlockPos>();
            for (BlockPos p : BlockPos.withinManhattan(spot, 5, 1, 5)) {
                if (VillageMeetingPlace.atAltar(room, spot, p)
                        && LoadedChunks.contains(level(), p)
                        && Passages.stand(level(), p, folk.getBbWidth(), folk.getBbHeight())
                                != null) {
                    alternatives.add(p.immutable());
                }
            }
            path = roadNavigation().planInteraction(alternatives);
        }
        if (path != null && roadNavigation().followInteraction(path, .85)) {
            resetStuck();
            nextWeddingRoute = now + 10;
            folk.setWorkStatus(Text.t("village.meeting.on_way", event.title));
        } else {
            // A saturated path budget should not cost the couple hundreds of ticks.
            nextWeddingRoute =
                    now
                            + (NavigationTargets.deferred(folk) ? 4 : 40)
                            + Math.floorMod(folk.getId(), 5);
        }
    }

    /** Keep discretionary festival movement on the same path planner as the gathering itself. */
    boolean walkDuringFestival(BlockPos destination, double speed) {
        return walkTo(destination, speed);
    }

    private double arrivalRadius(Events.Kind kind) {
        if (kind == Events.Kind.JUDGEMENT) return 2.5;
        if (room != null) return officiating ? 2.5 : 6;
        return keepingStall ? 1.6 : 8;
    }

    private int partyRadius() {
        if (this.browsing != null) return 2;
        return this.event != null && this.event.kind == Events.Kind.BIRTHDAY ? 7 : 12;
    }

    @Override
    public void stop() {
        if (this.officiating
                || this.memorial != null
                || this.event != null && this.event.kind == Events.Kind.FUNERAL) {
            this.folk.setAction(TownsfolkEntity.Action.IDLE);
        }

        if (this.event != null) {
            this.folk.setLastGatheredDay(Calendar.day(this.level()));
        }

        this.event = null;
        this.memorial = null;
        this.chapel = null;
        this.officiating = false;
        this.keepingStall = false;
        this.stall = null;
        this.browsing = null;
        this.room = null;
        this.facing = null;
        SitGoal.standUp(this.folk);
        this.folk.getNavigation().stop();
        this.folk.setWorkStatus(Component.empty());
        this.spot = null;
        this.chair = null;
        activities.stop(folk);

        this.festive = false;
        stallService.reset();
        this.retry = ownWeddingOnly ? 5 : Math.max(this.retry, 40);
    }
}
