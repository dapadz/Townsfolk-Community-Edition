package com.eli.townsfolk.village;

import com.eli.townsfolk.village.community.VillageEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.saveddata.SavedData;

/** Calendar independent of command-controlled daylight. */
public final class VillageClock extends SavedData {
    private long day;
    private long activeTicks;

    /**
     * Elapsed daylight ticks only. A sleep, calendar edit or clock command cannot add production.
     */
    public long activeTicks() {
        return activeTicks;
    }

    private int progress;
    private long lastTick = Long.MIN_VALUE;
    private boolean initialized;

    public long day() {
        return day;
    }

    public int progress() {
        return progress;
    }

    public static VillageClock get(ServerLevel level) {
        ServerLevel overworld = level.getServer().overworld();
        VillageClock clock =
                overworld
                        .getDataStorage()
                        .computeIfAbsent(
                                new Factory<>(VillageClock::new, VillageClock::load, null),
                                "townsfolk_calendar");
        if (!clock.initialized) {
            clock.day = Math.max(0, overworld.getDayTime() / 24000L);
            clock.progress = (int) Math.floorMod(overworld.getDayTime(), 24000L);
            for (ServerLevel world : level.getServer().getAllLevels())
                for (Village v : VillageSavedData.get(world).villages.values()) {
                    for (VillageEvent event : v.history) clock.day = Math.max(clock.day, event.day);
                    clock.day =
                            Math.max(
                                    clock.day,
                                    Math.max(
                                            v.lastTaxDay,
                                            Math.max(v.lastFestivalDay, v.lastSocialDay)));
                }
            clock.initialized = true;
            clock.setDirty();
        }
        return clock;
    }

    public void advance(long ticks) {
        if (ticks <= 0) return;
        long total = progress + ticks;
        day += total / 24000L;
        progress = (int) (total % 24000L);
        setDirty();
    }

    public void sleep() {
        day++;
        progress = 0;
        setDirty();
    }

    public void setDay(long value) {
        day = Math.max(0, value);
        progress = 0;
        setDirty();
    }

    public static void tick(ServerLevel level) {
        if (level != level.getServer().overworld()) return;
        VillageClock clock = get(level);
        long now = level.getGameTime();
        if (clock.lastTick != Long.MIN_VALUE
                && now > clock.lastTick
                && level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT)) {
            clock.activeTicks += now - clock.lastTick;
            clock.advance(now - clock.lastTick);
        }
        clock.lastTick = now;
    }

    public static VillageClock load(CompoundTag t, HolderLookup.Provider provider) {
        VillageClock c = new VillageClock();
        c.day = Math.max(0, t.getLong("day"));
        c.progress = Math.floorMod(t.getInt("progress"), 24000);
        c.activeTicks = Math.max(0, t.getLong("activeTicks"));
        c.initialized = true;
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider provider) {
        t.putLong("day", day);
        t.putInt("progress", progress);
        t.putLong("activeTicks", activeTicks);
        return t;
    }
}
