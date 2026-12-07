package com.eli.townsfolk.village.justice;

import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.village.Calendar;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Durable single-case state for {@link VillageJustice}. The court alone advances stages. The
 * suspect's identity in an unsolved case belongs to the server save and must be redacted before a
 * case is sent to a client.
 */
final class JusticeCase {
    enum Stage {
        INVESTIGATING,
        WANTED,
        REVIEW,
        WAIT_CELL,
        HELD,
        SERVING,
        LIFE,
        SERVICE,
        PUBLIC,
        FINED,
        PARDONED,
        RELEASED,
        EXECUTED,
        CANCELLED,
        EXILED,
        WARNED,
        EXTENDED,
        UNSOLVED,
        COMPLETED;

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        boolean closed() {
            return switch (this) {
                case INVESTIGATING,
                        WANTED,
                        REVIEW,
                        WAIT_CELL,
                        HELD,
                        SERVING,
                        LIFE,
                        SERVICE,
                        PUBLIC ->
                        false;
                default -> true;
            };
        }
    }

    UUID id = UUID.randomUUID(), accused, victim;
    String name, victimName = "", judge = "", officerName = "";
    UUID judgeId, officerId;
    long retryCell;
    long source;
    Crime crime;
    Stage state = Stage.WANTED;
    BlockPos at, gathering;
    String location = "";

    /** Monetary amounts are hundredths of an emerald. Civil loans stay in the bank contract. */
    int damage, repaid, fine, paid;

    /** Dates use the village calendar. Remaining custody is counted in observed ticks. */
    long day, until = -1, remaining, scheduled = -1;

    /** Server game time of the arrest, independent of daylight commands. */
    long reviewAt;

    int start;
    boolean automatic, notified, convicted;
    boolean dog, patrol, life, revised;
    int witnesses, searches, shifts;
    long searched = -1, worked = -1;

    boolean unidentified() {
        return state == Stage.INVESTIGATING || state == Stage.UNSOLVED;
    }

    // Credit only intervals observed inside the cell. Never credit unloaded or escaped time.
    long lastClock = -1, lastTick = -1;

    private JusticeCase() {}

    JusticeCase(ServerLevel level, TownsfolkEntity who, Crime crime, BlockPos place) {
        day = Calendar.day(level);
        accused = who.getUUID();
        name = who.getFullName();
        at = place.immutable();
        this.crime = crime;
        fine = crime.fine;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", id);
        t.putUUID("Accused", accused);
        t.putString("Name", name);
        if (victim != null) t.putUUID("Victim", victim);
        if (judgeId != null) t.putUUID("JudgeId", judgeId);
        if (officerId != null) t.putUUID("OfficerId", officerId);
        t.putString("Officer", officerName);
        t.putLong("Source", source);
        t.putString("VictimName", victimName);
        t.putString("Judge", judge);
        t.putString("Crime", crime.key());
        t.putString("State", state.name());
        t.putLong("At", at.asLong());
        t.putString("Location", location);
        t.putInt("Damage", damage);
        t.putInt("Repaid", repaid);
        t.putInt("Fine", fine);
        t.putInt("Paid", paid);
        t.putLong("Day", day);
        t.putLong("Until", until);
        t.putLong("ReviewAt", reviewAt);
        t.putLong("Remaining", remaining);
        t.putLong("Scheduled", scheduled);
        t.putInt("Start", start);
        t.putBoolean("Automatic", automatic);
        t.putBoolean("Notified", notified);
        t.putBoolean("Convicted", convicted);
        t.putBoolean("Dog", dog);
        t.putBoolean("Patrol", patrol);
        t.putInt("Witnesses", witnesses);
        t.putInt("Searches", searches);
        t.putLong("Searched", searched);
        t.putInt("Shifts", shifts);
        t.putLong("Worked", worked);
        t.putBoolean("Life", life);
        t.putBoolean("Revised", revised);
        if (gathering != null) t.putLong("Gathering", gathering.asLong());
        return t;
    }

    /** Ignore broken identities and unknown future stages instead of fabricating a ruling. */
    static @Nullable JusticeCase read(CompoundTag t) {
        if (!t.hasUUID("Id") || !t.hasUUID("Accused")) return null;
        var c = new JusticeCase();
        try {
            c.state = Stage.valueOf(t.getString("State"));
        } catch (IllegalArgumentException ex) {
            return null;
        }
        c.id = t.getUUID("Id");
        c.accused = t.getUUID("Accused");
        c.name = t.getString("Name");
        if (t.hasUUID("Victim")) c.victim = t.getUUID("Victim");
        if (t.hasUUID("JudgeId")) c.judgeId = t.getUUID("JudgeId");
        if (t.hasUUID("OfficerId")) c.officerId = t.getUUID("OfficerId");
        c.officerName = t.getString("Officer");
        c.source = t.getLong("Source");
        c.victimName = t.getString("VictimName");
        c.judge = t.getString("Judge");
        c.crime = Crime.byKey(t.getString("Crime"));
        c.at = BlockPos.of(t.getLong("At"));
        c.location = t.getString("Location");
        c.damage = Math.max(0, t.getInt("Damage"));
        c.repaid = Math.clamp(t.getInt("Repaid"), 0, c.damage);
        c.fine = Math.max(0, t.getInt("Fine"));
        c.paid = Math.clamp(t.getInt("Paid"), 0, c.fine);
        c.day = t.getLong("Day");
        c.until = t.getLong("Until");
        c.reviewAt = t.getLong("ReviewAt");
        c.remaining = Math.max(0, t.getLong("Remaining"));
        c.scheduled = t.getLong("Scheduled");
        c.start = t.getInt("Start");
        c.automatic = t.getBoolean("Automatic");
        c.notified = t.getBoolean("Notified");
        c.convicted = t.getBoolean("Convicted");
        c.dog = t.getBoolean("Dog");
        c.patrol = t.getBoolean("Patrol");
        c.witnesses = Math.max(0, t.getInt("Witnesses"));
        c.searches = Math.max(0, t.getInt("Searches"));
        if (t.contains("Searched")) c.searched = t.getLong("Searched");
        if (t.contains("Worked")) c.worked = t.getLong("Worked");
        c.shifts = Math.clamp(t.getInt("Shifts"), 0, 3);
        c.life = t.getBoolean("Life");
        c.revised = t.getBoolean("Revised");
        if (t.contains("Gathering")) c.gathering = BlockPos.of(t.getLong("Gathering"));
        return c;
    }
}
