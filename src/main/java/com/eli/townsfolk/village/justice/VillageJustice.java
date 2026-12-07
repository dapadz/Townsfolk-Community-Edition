package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.SitGoal;
import com.eli.townsfolk.entity.ai.nav.NavigationTargets;
import com.eli.townsfolk.entity.ai.nav.Passages;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageClock;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.VillageSavedData;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Bank;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.economy.ResourceLoan;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.family.HomeBeds;
import com.eli.townsfolk.village.justice.CityLaws.Penalty;
import com.eli.townsfolk.village.justice.JusticeCase.Stage;
import com.eli.townsfolk.world.LoadedChunks;
import com.google.gson.JsonArray;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;

/** Persistent docket. An arrest, a verdict, a term served and a pardon are separate transitions. */
public final class VillageJustice {
    private static final long DAY = 24000L;
    private static final int PUBLIC_LENGTH = 1200;
    private static final int ARCHIVE = 48;
    static final String PREFIX = "village.justice.";
    private final Village village;
    private final CourtDocket docket = new CourtDocket();

    public CityLaws laws() {
        return docket.laws;
    }

    private final GuardDispatch dispatch;
    private UUID executing;
    private long nextCollection;

    public VillageJustice(Village village) {
        this.village = village;
        dispatch = new GuardDispatch(village, docket.active.values());
    }

    public CompoundTag save() {
        return docket.save();
    }

    public void load(CompoundTag tag) {
        dispatch.clear();
        nextCollection = 0;
        docket.load(tag);
        Events.invalidate(village);
    }

    public boolean busy(UUID resident) {
        return docket.active.containsKey(resident);
    }

    public int criminalTerms(UUID resident) {
        return docket.criminalTerms.getOrDefault(resident, 0);
    }

    public int served(UUID resident) {
        return docket.terms.getOrDefault(resident, 0);
    }

    public boolean executing(UUID resident) {
        return resident.equals(executing);
    }

    /** Called only on permanent departure or death. Chunk unloads use Village.noteResident. */
    public void remove(UUID id) {
        dispatch.forget(id);
        village.cellOwners.values().removeIf(id::equals);
        if (executing(id)) return; // Entity.die is synchronous. The public event owns its outcome.
        var c = docket.active.remove(id);
        if (c != null) {
            c.state = c.unidentified() ? Stage.UNSOLVED : Stage.CANCELLED;
            c.until = -1;
            docket.history.addFirst(c);
            while (docket.history.size() > ARCHIVE) docket.history.removeLast();
            Events.invalidate(village);
        }
    }

    public boolean publicSentence(UUID resident) {
        JusticeCase c = docket.active.get(resident);
        return c != null && c.state == Stage.PUBLIC;
    }

    private static void dirty(ServerLevel level) {
        VillageSavedData.get(level).setDirty();
    }

    private void announce(ServerLevel level, Component line) {
        village.record(Calendar.day(level), VillageEvent.Kind.CRIME, line);
        VillageManager.get(level).announce(village, line);
        dirty(level);
    }

    private void close(ServerLevel level, JusticeCase c, Stage outcome) {
        if (!docket.active.remove(c.accused, c)) return;
        c.state = outcome;
        c.until = Calendar.day(level);
        dispatch.release(c.accused);
        docket.history.addFirst(c);
        while (docket.history.size() > ARCHIVE) docket.history.removeLast();
        dirty(level);
    }

    public boolean reportCrime(
            ServerLevel level,
            TownsfolkEntity accused,
            Crime crime,
            @Nullable TownsfolkEntity victim,
            int damage,
            BlockPos place) {
        if (crime == Crime.NONE
                || crime == Crime.DEBT
                || !accused.isAlive()
                || accused.isChild()
                || accused.isJailed()
                || accused.isUnderArrest()
                || accused.isAwaitingJudgement()
                || accused.isWanted()
                || docket.active.containsKey(accused.getUUID())) return false;
        if (crime == Crime.MURDER && (victim == null || victim.isAlive())) crime = Crime.ASSAULT;
        JusticeCase c = new JusticeCase(level, accused, crime, place);
        c.damage = Math.max(0, damage);
        if (victim != null) {
            c.victim = victim.getUUID();
            c.victimName = victim.getFullName();
        }
        Building site = village.buildingAt(place);
        if (site != null) c.location = site.type.key();
        docket.active.put(c.accused, c);
        accused.setWanted(crime, c.victim, c.damage);
        village.noteCrime(c.day);
        for (var witness : village.residents()) {
            if (witness != accused
                    && witness.isAlive()
                    && !witness.isSleeping()
                    && witness.distanceToSqr(accused) < 196
                    && witness.hasLineOfSight(accused)) {
                witness.addHappiness(-3);
                witness.addGrudge(c.accused, 10);
            }
        }
        announce(level, Text.t(PREFIX + "reported", c.name, crime.displayName));
        return true;
    }

    /** The actual thief is retained only on the server until an investigation succeeds. */
    void unidentified(
            ServerLevel level,
            TownsfolkEntity thief,
            Crime crime,
            @Nullable TownsfolkEntity victim,
            int amount,
            BlockPos place,
            int witnesses,
            boolean patrol) {
        JusticeCase c = new JusticeCase(level, thief, crime, place);
        c.state = Stage.INVESTIGATING;
        c.witnesses = witnesses;
        c.patrol = patrol;
        c.damage = amount;
        c.until = c.day + 3;
        if (victim != null) {
            c.victim = victim.getUUID();
            c.victimName = victim.getFullName();
        }
        var site = village.buildingAt(place);
        if (site != null) c.location = site.type.key();
        docket.active.put(c.accused, c);
        village.noteCrime(c.day);
        announce(level, Text.t(PREFIX + "unknown", crime.displayName, Economy.format(amount)));
    }

    /** Dispatch carries a case ID and a scene, never the hidden suspect. */
    public record Scene(UUID id, BlockPos at) {}

    /** Assign one available guard without disclosing the identity of the suspect. */
    public @Nullable Scene investigate(ServerLevel level, TownsfolkEntity guard) {
        return dispatch.investigate(level, guard);
    }

    public void abandon(Scene scene, TownsfolkEntity officer) {
        dispatch.abandon(scene, officer);
    }

    /**
     * One physical search per village day, with evidence from the original scene and a nearby dog.
     */
    public boolean search(ServerLevel level, Scene scene, TownsfolkEntity officer) {
        var search = dispatch.inspect(level, scene, officer);
        if (search == null) return false;
        JusticeCase c = search.file();
        TownsfolkEntity thief = search.suspect();
        dirty(level);
        if (level.random.nextInt(100) >= search.chance()) return false;
        c.state = Stage.WANTED;
        c.until = -1;
        thief.setWanted(c.crime, c.victim, c.damage);
        var victim = c.victim == null ? null : person(level, c.victim);
        if (victim != null) victim.addGrudge(c.accused, 25);
        announce(level, Text.t(PREFIX + "solved", c.officerName, c.name));
        return true;
    }

    @Nullable TownsfolkEntity person(ServerLevel level, UUID id) {
        return GuardDispatch.loaded(level, id);
    }

    /** Both police and debt escorts must acquire the same claim before starting a trip. */
    public boolean claim(ServerLevel level, TownsfolkEntity officer, TownsfolkEntity suspect) {
        return dispatch.claim(level, officer, suspect);
    }

    public void unclaim(TownsfolkEntity officer, TownsfolkEntity suspect) {
        dispatch.unclaim(officer, suspect);
    }

    /** Claim the most urgent outstanding warrant that this guard can handle. */
    public @Nullable TownsfolkEntity dispatch(ServerLevel level, TownsfolkEntity guard) {
        return dispatch.nextSuspect(level, guard);
    }

    public record Placement(Building jail, JailCells.Cell cell) {}

    public @Nullable Placement reserve(ServerLevel level, TownsfolkEntity suspect) {
        return dispatch.reserve(level, suspect);
    }

    public void caught(ServerLevel level, TownsfolkEntity suspect) {
        JusticeCase c = docket.active.get(suspect.getUUID());
        if (c == null) return;
        dispatch.rememberOfficer(level, c);
        if (c.state != Stage.WANTED) return;
        c.state = Stage.REVIEW;
        c.reviewAt = level.getGameTime();
        village.defense.arrest(level);
        announce(level, Text.t(PREFIX + "arrested", c.name, c.crime.displayName));
    }

    public boolean reviewing(UUID suspect) {
        var c = docket.active.get(suspect);
        return c != null && c.state == Stage.REVIEW;
    }

    private void recover(ServerLevel level, JusticeCase c, TownsfolkEntity accused, int reserve) {
        int before = accused.spendable();
        if (c.damage > c.repaid) {
            TownsfolkEntity victim = c.victim == null ? null : person(level, c.victim);
            if (c.victim == null || victim != null) {
                int refunded = accused.spend(Math.min(c.damage - c.repaid, before - reserve));
                if (victim != null) victim.credit(refunded);
                else village.receiveRestitution(level, refunded);
                c.repaid += refunded;
            }
        }
        if (c.repaid == c.damage && c.fine > c.paid) {
            int amount = accused.spend(Math.min(c.fine - c.paid, accused.spendable() - reserve));
            village.receiveFine(level, amount);
            c.paid += amount;
        }
        if (accused.spendable() != before) dirty(level);
    }

    // Only settled verdicts are collectible. Never turn an outstanding fine into another sentence.
    private void collectOutstanding(ServerLevel level) {
        if (level.getGameTime() < nextCollection) return;
        nextCollection = level.getGameTime() + 200;
        for (JusticeCase c : docket.history.reversed()) {
            if (c.state != Stage.FINED
                            && c.state != Stage.RELEASED
                            && c.state != Stage.WARNED
                            && c.state != Stage.COMPLETED
                            && c.state != Stage.PARDONED
                    || c.damage == c.repaid && c.paid == c.fine) continue;
            var who = person(level, c.accused);
            if (who != null
                    && who.getVillage() == village
                    && !who.isJailed()
                    && !who.isUnderArrest()
                    && who.spendable() > VillageEconomy.FOOD_RESERVE)
                recover(level, c, who, VillageEconomy.FOOD_RESERVE);
        }
    }

    public boolean hasHearings() {
        return docket.active.values().stream().anyMatch(c -> c.state == Stage.REVIEW);
    }

    /** A clerk without a usable courthouse cannot decide a case on the road. */
    public boolean review(ServerLevel level, TownsfolkEntity judge, Building court) {
        if (judge.getProfession() != Profession.JUDGE
                || judge.isIll()
                || judge.isJailed()
                || judge.isUnderArrest()
                || !judge.isAlive()
                || judge.isSleeping()
                || judge.getVillage() != village
                || court.type != BuildingType.COURT
                || !court.contains(judge.blockPosition())
                || !ProfessionBuildings.equipped(level, court)
                || village.buildings.get(court.framePos.asLong()) != court) return false;
        BlockPos desk = ProfessionBuildings.station(level, court, s -> s.is(Blocks.LECTERN));
        if (desk == null || !desk.closerThan(judge.blockPosition(), 4)) return false;
        for (JusticeCase c : docket.active.values()) {
            if (c.state != Stage.REVIEW
                    || c.accused.equals(judge.getUUID())
                    || judge.getUUID().equals(c.victim)) continue;
            var suspect = person(level, c.accused);
            if (suspect == null) continue;
            c.judge = judge.getFullName();
            c.judgeId = judge.getUUID();
            c.source = court.framePos.asLong();
            decide(level, c, suspect);
            return true;
        }
        return false;
    }

    public void reviewDebt(ServerLevel level, TownsfolkEntity borrower, ResourceLoan loan) {
        if (docket.active.containsKey(borrower.getUUID())
                || !Bank.canRefer(village, borrower, loan, Calendar.day(level))) return;
        JusticeCase c = new JusticeCase(level, borrower, Crime.DEBT, BlockPos.of(loan.bank));
        c.location = BuildingType.BANK.key();
        c.reviewAt = level.getGameTime();
        c.state = Stage.REVIEW;
        docket.active.put(c.accused, c);
        announce(level, Text.t("village.bank.review", c.name, Economy.format(loan.balance)));
    }

    private void decide(ServerLevel level, JusticeCase c, TownsfolkEntity suspect) {
        if (c.state != Stage.REVIEW) return;
        if (c.judgeId == null) c.source = village.townHallFrame.asLong();
        if (c.crime == Crime.DEBT) {
            var loan = village.resourceLoans.get(c.accused);
            if (loan == null || !Bank.canRefer(village, suspect, loan, Calendar.day(level))) {
                close(level, c, Stage.CANCELLED);
                return;
            }
            if (docket.laws.penalty(Crime.DEBT) == Penalty.EXTENSION) {
                loan.dueDay = Calendar.day(level) + 7;
                loan.judged = false;
                close(level, c, Stage.EXTENDED);
                announce(level, Text.t(PREFIX + "extended", c.name, Economy.format(loan.balance)));
                return;
            }
            // Only a reviewed case can be handed to the debt escort. No second fine or principal.
            loan.judged = true;
            c.state = Stage.WAIT_CELL;
            announce(
                    level,
                    Text.t(
                            PREFIX + "decision",
                            c.judge.isBlank()
                                    ? BuildingType.TOWN_HALL.displayName
                                    : Text.literal(c.judge),
                            c.name,
                            c.crime.displayName));
            return;
        }
        var penalty = docket.laws.penalty(c.crime);
        if (penalty == Penalty.WARNING || penalty == Penalty.SERVICE) c.fine = 0;
        recover(level, c, suspect, 0);
        Component court =
                c.judge.isBlank() ? BuildingType.TOWN_HALL.displayName : Text.literal(c.judge);
        if (penalty == Penalty.WARNING) {
            suspect.clearWanted();
            close(level, c, Stage.WARNED);
            announce(level, Text.t(PREFIX + "warned", c.name));
            return;
        }
        if (penalty == Penalty.EXILE) {
            if (canExile(suspect)) {
                convict(c, suspect);
                exile(level, c, suspect);
                return;
            }
            // The court cannot abandon dependants or destroy unsettled bank contracts.
            penalty = Penalty.REVIEW;
        }
        if (penalty != Penalty.REVIEW) {
            convict(c, suspect);
            if (penalty == Penalty.SERVICE && suspect.isResident()) {
                service(level, c, suspect);
                return;
            }
            if (!c.crime.isCapital()
                    && (penalty == Penalty.FINE
                            || !village.has(BuildingType.JAIL)
                            || !suspect.isResident())) {
                suspect.clearWanted();
                suspect.addHappiness(-10);
                close(level, c, Stage.FINED);
                announce(
                        level,
                        Text.t(
                                PREFIX + "fine",
                                court,
                                c.name,
                                Economy.format(c.fine),
                                Economy.format(c.repaid)));
                return;
            }
        }
        c.life = penalty == Penalty.LIFE;
        c.state = Stage.WAIT_CELL;
        if (c.crime.isCapital()
                && !c.convicted
                && (!suspect.isResident() || !village.has(BuildingType.JAIL))) {
            hold(level, c, suspect);
        } else {
            announce(level, Text.t(PREFIX + "decision", court, c.name, c.crime.displayName));
        }
    }

    private boolean canExile(TownsfolkEntity suspect) {
        UUID id = suspect.getUUID();
        return suspect.isResident()
                && !suspect.isMarried()
                && village.historyFamily.dependents(id, null).isEmpty()
                && !village.resourceLoans.containsKey(id)
                && village.bankAccounts.savings(id) == 0
                && !suspect.services.onDelivery
                && !suspect.isSworn();
    }

    private void exile(ServerLevel level, JusticeCase c, TownsfolkEntity suspect) {
        close(level, c, Stage.EXILED);
        suspect.clearWanted();
        release(level, suspect);
        suspect.leaveInExile(village.id);
        Events.invalidate(village);
        announce(level, Text.t(PREFIX + "exiled", c.name));
    }

    private void service(ServerLevel level, JusticeCase c, TownsfolkEntity suspect) {
        suspect.clearWanted();
        if (suspect.isJailed() || suspect.services.cellBed != null) release(level, suspect);
        c.state = Stage.SERVICE;
        c.fine = c.paid;
        c.shifts = Math.clamp(c.crime.jailDays + 1, 1, 3);
        c.until = -1;
        dispatch.release(c.accused);
        announce(level, Text.t(PREFIX + "service", c.name, c.shifts));
    }

    public boolean serviceDue(TownsfolkEntity worker) {
        var c = docket.active.get(worker.getUUID());
        return c != null
                && c.state == Stage.SERVICE
                && c.shifts > 0
                && c.worked < Calendar.day(worker.level());
    }

    /** The square receives a real shift, never an offline credit or a wage payment. */
    public boolean completeShift(ServerLevel level, TownsfolkEntity worker, BlockPos site) {
        if (worker.getVillage() != village
                || !serviceDue(worker)
                || !site.equals(village.square(level))
                || !NavigationTargets.atInteraction(worker, site, null, 2.8)
                || worker.isIll()
                || worker.isSleeping()
                || worker.isJailed()
                || worker.isUnderArrest()) return false;
        JusticeCase c = docket.active.get(worker.getUUID());
        c.worked = Calendar.day(level);
        for (var neighbour : village.residents()) {
            if (neighbour != worker
                    && neighbour.isAlive()
                    && neighbour.blockPosition().closerThan(site, 10)) neighbour.addHappiness(1);
        }
        worker.remember(Text.t(PREFIX + "sweep"));
        if (--c.shifts == 0) {
            close(level, c, Stage.COMPLETED);
            announce(level, Text.t(PREFIX + "completed", c.name));
        }
        dirty(level);
        return true;
    }

    public void noCell(ServerLevel level, TownsfolkEntity suspect) {
        JusticeCase c = docket.active.get(suspect.getUUID());
        if (c == null || c.state != Stage.WAIT_CELL) return;
        if (c.crime.isCapital() && !c.convicted) {
            hold(level, c, suspect);
        } else if (!c.notified) {
            c.notified = true;
            announce(level, Text.t(PREFIX + "full", c.name));
        }
    }

    private void hold(ServerLevel level, JusticeCase c, TownsfolkEntity suspect) {
        c.state = Stage.HELD;
        c.until = Calendar.day(level) + 11;
        suspect.clearWanted();
        suspect.setAwaitingJudgement(true);
        if (suspect.services.cellBed != null) suspect.jail(c.until);
        announce(level, Text.t(PREFIX + "held", c.name));
    }

    public boolean admit(ServerLevel level, TownsfolkEntity suspect) {
        JusticeCase c = docket.active.get(suspect.getUUID());
        if (c == null
                || c.state != Stage.WAIT_CELL
                || suspect.services.cellBed == null
                || suspect.isJailed()) return false;
        if (c.crime.isCapital() && !c.convicted) hold(level, c, suspect);
        else begin(level, c, suspect, c.crime.isCapital() ? 30 : Math.max(1, c.crime.jailDays));
        return true;
    }

    public boolean detainDebtor(ServerLevel level, TownsfolkEntity suspect, ResourceLoan loan) {
        JusticeCase c = docket.active.get(suspect.getUUID());
        if (c != null && (c.crime != Crime.DEBT || c.state != Stage.WAIT_CELL)
                || suspect.isJailed()
                || suspect.isWanted()
                || suspect.services.cellBed == null
                || village.resourceLoans.get(suspect.getUUID()) != loan
                || !Bank.requiresDetention(level, village, suspect, loan)) return false;
        if (c == null) c = new JusticeCase(level, suspect, Crime.DEBT, BlockPos.of(loan.bank));
        dispatch.rememberOfficer(level, c);
        c.location = BuildingType.BANK.key();
        docket.active.put(c.accused, c);
        loan.sentenced = true;
        begin(level, c, suspect, c.crime.jailDays);
        return true;
    }

    private void begin(ServerLevel level, JusticeCase c, TownsfolkEntity suspect, int days) {
        c.state = c.life ? Stage.LIFE : Stage.SERVING;
        c.remaining = days * DAY;
        c.until = c.life ? Integer.MAX_VALUE : Calendar.day(level) + days;
        c.lastClock = clock(level);
        c.lastTick = level.getGameTime();
        suspect.clearWanted();
        suspect.setAwaitingJudgement(false);
        suspect.jail(c.until);
        suspect.addHappiness(-25);
        announce(
                level,
                c.life
                        ? Text.t(PREFIX + "life", c.name)
                        : Text.t(PREFIX + "sentence", c.name, c.crime.displayName, days));
    }

    public boolean judge(ServerLevel level, UUID accused, boolean pardon) {
        var suspect = person(level, accused);
        if (suspect == null || !suspect.isAwaitingJudgement() || suspect.getVillage() != village)
            return false;
        JusticeCase c = docket.active.get(accused);
        if (c == null) c = restore(level, suspect);
        if (c == null || c.state != Stage.HELD || !c.crime.isCapital() || c.automatic) return false;
        suspect.setAwaitingJudgement(false);
        if (pardon) {
            close(level, c, Stage.PARDONED);
            release(level, suspect);
            suspect.addHappiness(30);
            announce(level, Text.t("text.townsfolk.villagemanager.s_was_pardoned.953b7d", c.name));
        } else {
            convict(c, suspect);
            sentence(level, c, suspect, false);
        }
        return true;
    }

    /** The owner can commute a confirmed sentence once. Restitution survives a pardon. */
    public enum Decision {
        PARDON,
        SERVICE,
        CUSTODY,
        LIFE,
        EXILE,
        EXECUTE
    }

    boolean allowed(JusticeCase c, TownsfolkEntity suspect, Decision decision) {
        if ((c.revised && decision != Decision.PARDON)
                || suspect.getVillage() != village
                || c.crime == Crime.NONE
                || c.state.closed()
                || c.state == Stage.WANTED
                || c.state == Stage.REVIEW
                || c.state == Stage.INVESTIGATING) return false;
        return switch (decision) {
            case PARDON -> true;
            case SERVICE ->
                    c.state != Stage.SERVICE
                            && c.state != Stage.PUBLIC
                            && CityLaws.choices(c.crime).contains(Penalty.SERVICE);
            case CUSTODY -> c.crime.isCapital() && (c.state == Stage.HELD || c.state == Stage.LIFE);
            case LIFE -> c.crime.isCapital() && c.state == Stage.HELD;
            case EXILE -> c.crime.isCapital() && canExile(suspect);
            case EXECUTE -> c.crime.isCapital() && c.state == Stage.HELD;
        };
    }

    public boolean revise(ServerLevel level, UUID caseId, long choice) {
        if (choice < 0 || choice >= Decision.values().length) return false;
        var c =
                docket.active.values().stream()
                        .filter(entry -> entry.id.equals(caseId))
                        .findFirst()
                        .orElse(null);
        if (c == null) return false;
        var decision = Decision.values()[(int) choice];
        var suspect = person(level, c.accused);
        if (suspect == null || !allowed(c, suspect, decision)) return false;
        if (decision == Decision.EXECUTE) return judge(level, c.accused, false);
        c.revised = true;
        Events.invalidate(village);
        switch (decision) {
            case PARDON -> {
                if (c.crime == Crime.DEBT) {
                    var loan = village.resourceLoans.get(c.accused);
                    if (loan != null && loan.judged) {
                        loan.judged = false;
                        loan.sentenced = true;
                    }
                }
                c.fine = c.paid;
                suspect.clearWanted();
                close(level, c, Stage.PARDONED);
                release(level, suspect);
                suspect.addHappiness(30);
                announce(
                        level,
                        Text.t("text.townsfolk.villagemanager.s_was_pardoned.953b7d", c.name));
            }
            case SERVICE -> service(level, c, suspect);
            case LIFE, CUSTODY -> {
                convict(c, suspect);
                c.life = decision == Decision.LIFE;
                suspect.setAwaitingJudgement(false);
                if (suspect.isJailed()) begin(level, c, suspect, 30);
                else {
                    c.state = Stage.WAIT_CELL;
                    suspect.setWanted(c.crime, c.victim, 0);
                    noCell(level, suspect);
                }
            }
            case EXILE -> {
                convict(c, suspect);
                exile(level, c, suspect);
            }
            default -> {
                return false;
            }
        }
        dirty(level);
        return true;
    }

    public boolean lifeSentence(UUID id) {
        var c = docket.active.get(id);
        return c != null && c.state == Stage.LIFE;
    }

    private void convict(JusticeCase c, TownsfolkEntity suspect) {
        if (!c.convicted) suspect.addConviction();
        c.convicted = true;
    }

    private void release(ServerLevel level, TownsfolkEntity suspect) {
        boolean inside =
                village.buildingsOf(BuildingType.JAIL).stream()
                        .anyMatch(b -> b.contains(suspect.blockPosition()));
        suspect.release();
        if (inside) VillageManager.get(level).turnOut(village, suspect);
    }

    private static long clock(ServerLevel level) {
        var clock = VillageClock.get(level);
        return clock.day() * DAY + clock.progress();
    }

    private void serve(ServerLevel level, JusticeCase c, TownsfolkEntity prisoner) {
        if (!prisoner.isJailed()) {
            close(level, c, Stage.CANCELLED);
            return;
        }
        long now = level.getGameTime(), time = clock(level);
        var bed = prisoner.services.cellBed;
        var jail = bed == null ? null : village.pointBuilding(bed);
        boolean inside =
                jail != null
                        && jail.type == BuildingType.JAIL
                        && !prisoner.services.escaping
                        && !prisoner.isUnderArrest()
                        && LoadedChunks.contains(level, bed)
                        && HomeBeds.isPresent(level, bed)
                        && JailCells.cells(level, jail).stream()
                                .anyMatch(
                                        cell ->
                                                cell.bed().equals(bed)
                                                        && cell.interior()
                                                                .contains(
                                                                        prisoner.blockPosition()));
        if (inside && c.lastClock >= 0 && c.lastTick <= now && now - c.lastTick <= 200)
            c.remaining = Math.max(0, c.remaining - Math.clamp(time - c.lastClock, 0, DAY));
        c.lastClock = inside ? time : -1;
        c.lastTick = now;
        long estimate = Math.floorDiv(time + c.remaining, DAY);
        if (c.until != estimate) {
            c.until = estimate;
            prisoner.jail(estimate);
        }
        if (!inside || c.remaining > 0) return;
        int n = docket.terms.merge(c.accused, 1, Integer::sum);
        int criminal =
                c.crime == Crime.DEBT || c.crime == Crime.NONE
                        ? 0
                        : docket.criminalTerms.merge(c.accused, 1, Integer::sum);
        if (docket.laws.automatic() && criminal >= 6) {
            sentence(level, c, prisoner, true);
            return;
        }
        close(level, c, Stage.RELEASED);
        release(level, prisoner);
        prisoner.addHappiness(15);
        announce(level, Text.t(PREFIX + "released", c.name, n));
    }

    private @Nullable JusticeCase restore(ServerLevel level, TownsfolkEntity folk) {
        // Old saves only know an outstanding charge or the current end date, not past docket.terms.
        if (!folk.isWanted() && !folk.isJailed() && !folk.isAwaitingJudgement()) return null;
        Crime crime = folk.isAwaitingJudgement() ? Crime.MURDER : folk.getWantedFor();
        JusticeCase c = new JusticeCase(level, folk, crime, folk.blockPosition());
        if (folk.isAwaitingJudgement() || folk.isJailed()) {
            c.convicted = true;
            c.until = folk.getJailUntil();
            if (folk.isAwaitingJudgement()) {
                c.state = Stage.HELD;
                c.until += 5;
            } else {
                c.state = Stage.SERVING;
                c.remaining = Math.max(0, c.until * DAY - clock(level));
            }
        } else {
            c.damage = folk.getStolenValue();
            c.victim = folk.getVictim();
            if (c.victim != null && person(level, c.victim) != null)
                c.victimName = person(level, c.victim).getFullName();
        }
        docket.active.put(c.accused, c);
        dirty(level);
        return c;
    }

    public void tick(ServerLevel level) {
        collectOutstanding(level);
        dispatch.expire(level.getGameTime());
        for (var folk : village.residents()) {
            if (folk.isAlive()
                    && !docket.active.containsKey(folk.getUUID())
                    && (folk.isWanted() || folk.isJailed() || folk.isAwaitingJudgement()))
                restore(level, folk);
        }
        for (JusticeCase c : List.copyOf(docket.active.values())) {
            if (c.state == Stage.INVESTIGATING) {
                if (Calendar.day(level) >= c.until) close(level, c, Stage.UNSOLVED);
                continue;
            }
            var who = person(level, c.accused);
            if (who == null) {
                c.lastClock = -1;
                continue;
            }
            switch (c.state) {
                case REVIEW -> {
                    long waited = level.getGameTime() - c.reviewAt;
                    if (waited >= 600
                            || waited >= 60
                                    && (!village.has(BuildingType.COURT)
                                            || village.countProfession(Profession.JUDGE) == 0))
                        decide(level, c, who);
                }
                case HELD -> {
                    if (Calendar.day(level) < c.until) continue;
                    convict(c, who);
                    who.setAwaitingJudgement(false);
                    if (who.isJailed()) begin(level, c, who, 30);
                    else {
                        c.state = Stage.WAIT_CELL;
                        who.setWanted(c.crime, c.victim, 0);
                        noCell(level, who);
                    }
                }
                case WAIT_CELL -> {
                    if (c.crime == Crime.DEBT) {
                        var loan = village.resourceLoans.get(c.accused);
                        if (loan == null || !Bank.requiresDetention(level, village, who, loan))
                            close(level, c, Stage.CANCELLED);
                    }
                }
                case SERVING -> serve(level, c, who);
                case LIFE -> {
                    if (!who.isJailed()) close(level, c, Stage.CANCELLED);
                }
                case PUBLIC -> {
                    if (c.automatic
                            && (!docket.laws.automatic()
                                    || c.crime == Crime.DEBT
                                    || criminalTerms(c.accused) < 6)) {
                        close(level, c, Stage.RELEASED);
                        release(level, who);
                        Events.invalidate(village);
                        announce(level, Text.t(PREFIX + "released", c.name, served(c.accused)));
                    } else publicTick(level, c, who);
                }
                default -> {}
            }
        }
    }

    private void sentence(
            ServerLevel level, JusticeCase c, TownsfolkEntity who, boolean automatic) {
        c.state = Stage.PUBLIC;
        c.automatic = automatic;
        c.notified = false;
        who.setAwaitingJudgement(false);
        who.services.escaping = false;
        planGathering(level, c);
        who.jail(c.scheduled);
        announce(
                level,
                Text.t(PREFIX + (automatic ? "sixth" : "capital"), c.name, Events.clock(c.start)));
    }

    private void planGathering(ServerLevel level, JusticeCase c) {
        c.gathering = village.square(level);
        c.scheduled = Calendar.day(level);
        c.start = Math.max(2000, (int) Math.floorMod(level.getDayTime(), DAY) + 100);
        for (JusticeCase other : docket.active.values()) {
            if (other != c && other.state == Stage.PUBLIC && other.scheduled >= c.scheduled) {
                c.start =
                        other.scheduled == c.scheduled
                                ? Math.max(c.start, other.start + PUBLIC_LENGTH + 100)
                                : other.start + PUBLIC_LENGTH + 100;
                c.scheduled = other.scheduled;
            }
        }
        if (c.start + PUBLIC_LENGTH > 12000) {
            c.scheduled++;
            c.start = 2000;
        }
        c.until = c.scheduled;
        Events.invalidate(village);
        dirty(level);
    }

    private void publicTick(ServerLevel level, JusticeCase c, TownsfolkEntity who) {
        long today = Calendar.day(level);
        int now = (int) Math.floorMod(level.getDayTime(), DAY);
        if (today < c.scheduled || today == c.scheduled && now < c.start) return;
        // Never conclude an event off screen while its district or the prisoner is unloaded.
        if (today > c.scheduled
                || now >= c.start + PUBLIC_LENGTH
                || c.gathering == null
                || !LoadedChunks.contains(level, c.gathering)) {
            planGathering(level, c);
            return;
        }
        if (!c.notified) {
            c.notified = true;
            announce(level, Text.t(PREFIX + "gather", c.name));
        }
        if (now < c.start + PUBLIC_LENGTH - 500) return;
        for (var tile : BlockPos.withinManhattan(c.gathering, 4, 3, 4)) {
            if (!LoadedChunks.contains(level, tile)) continue;
            var spot = Passages.stand(level, tile, who.getBbWidth(), who.getBbHeight());
            if (spot == null) continue;
            if (who.isSleeping()) who.stopSleeping();
            SitGoal.standUp(who);
            who.getNavigation().stop();
            if (who.distanceToSqr(spot) > 1) who.teleportTo(spot.x, spot.y, spot.z);
            if (now < c.start + PUBLIC_LENGTH - 200) return;
            executing = c.accused;
            try {
                who.kill();
            } finally {
                executing = null;
            }
            if (!who.isAlive()) {
                close(level, c, Stage.EXECUTED);
                Events.invalidate(village);
                for (var witness : village.residents()) {
                    if (witness.isAlive() && witness.distanceToSqr(who) < 144)
                        witness.addHappiness(-8);
                }
            }
            return;
        }
    }

    public List<Events.Event> gatherings(long day) {
        List<Events.Event> result = new ArrayList<>();
        for (JusticeCase c : docket.active.values()) {
            if (c.state != Stage.PUBLIC || c.scheduled != day || c.gathering == null) continue;
            Set<UUID> guests = new HashSet<>();
            village.residents().stream()
                    .filter(
                            f ->
                                    f.isAlive()
                                            && !f.isChild()
                                            && !f.isJailed()
                                            && !f.isUnderArrest()
                                            && !f.isIll()
                                            && !f.isWanted()
                                            && !f.getUUID().equals(c.accused))
                    .sorted(Comparator.comparingDouble(f -> f.blockPosition().distSqr(c.gathering)))
                    .limit(12)
                    .forEach(f -> guests.add(f.getUUID()));
            result.add(
                    new Events.Event(
                            Events.Kind.JUDGEMENT,
                            Calendar.Gathering.BELL,
                            c.gathering,
                            c.start,
                            c.start + PUBLIC_LENGTH,
                            Text.t(PREFIX + "event", c.name),
                            guests,
                            c.accused));
        }
        return result;
    }

    public JsonArray notices(ServerLevel level) {
        var result = new JsonArray();
        for (JusticeCase c : docket.active.values()) {
            var suspect =
                    c.state == Stage.SERVING || c.state == Stage.LIFE
                            ? person(level, c.accused)
                            : null;
            boolean escaped = suspect != null && suspect.services.escaping;
            if (c.state != Stage.WANTED && !escaped) continue;
            result.add(
                    Text.row(
                            "minecraft:shield",
                            c.name,
                            Text.t(PREFIX + "state." + (escaped ? "escaped" : "wanted")),
                            c.crime.displayName));
            if (result.size() >= 64) break;
        }
        return result;
    }

    public JsonArray report(ServerLevel level) {
        return new CourtReport(this, village).rows(level, docket);
    }

    @Nullable TownsfolkEntity assignedOfficer(ServerLevel level, UUID accused) {
        return dispatch.assignedOfficer(level, accused);
    }
}
