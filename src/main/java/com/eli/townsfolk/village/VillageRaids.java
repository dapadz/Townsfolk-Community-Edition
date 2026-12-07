package com.eli.townsfolk.village;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.world.LoadedChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.raid.Raid;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates vanilla raids with each town's evening roll, bell and resident memories. A natural
 * raid still needs an observer and a claimed point of interest in loaded chunks.
 */
final class VillageRaids {
    private final VillageManager manager;
    private final ServerLevel level;
    private final VillageSavedData data;

    VillageRaids(VillageManager manager, ServerLevel level, VillageSavedData data) {
        this.manager = manager;
        this.level = level;
        this.data = data;
    }

    /** Consume at most one roll per eligible dusk, including across world reloads. */
    void tryStart(Village village) {
        if (!TownsfolkConfig.raidsEnabled()
                || village.townHall() == null
                || !LoadedChunks.contains(level, village.townHallFrame)) return;
        double chance = TownsfolkConfig.raidChance();
        long hour = Math.floorMod(level.getDayTime(), 24000L);
        if (chance <= 0 || hour < 12000 || hour > 13000) return;
        long day = Calendar.day(level);
        if (village.raidRollDay == day
                || day - village.lastRaidDay < TownsfolkConfig.raidCooldown()
                || village.residents().size() < TownsfolkConfig.raidMinPopulation()
                || level.getRaids().getNearbyRaid(village.center(), 16384) != null) return;
        ServerPlayer witness =
                level.players().stream()
                        .filter(p -> !p.isSpectator() && village.isInside(p.blockPosition()))
                        .findFirst()
                        .orElse(null);
        if (witness == null) return;
        village.raidRollDay = day;
        data.setDirty();
        if (level.getRandom().nextDouble() >= chance) return;
        manager.holdHomes(village);
        BlockPos target = raidCentre(village);
        if (target == null) {
            Townsfolk.LOGGER.debug(
                    "Village {} has no claimed bed or bell for raiders to march on", village.name);
            return;
        }
        Raid raid = level.getRaids().createOrExtendRaid(witness, target);
        if (raid == null) return;
        village.lastRaidDay = day;
        int residents = village.residents().size();
        int strength = residents >= 60 ? 3 : residents >= 30 ? 2 : 1;
        if (raid.getRaidOmenLevel() < strength)
            raid.setRaidOmenLevel(Math.min(strength, raid.getMaxRaidOmenLevel()));
    }

    private @Nullable BlockPos raidCentre(Village village) {
        BlockPos center = village.center();
        PoiManager poiManager = this.level.getPoiManager();
        BlockPos pos = null;
        double bestDistance = Double.MAX_VALUE;

        for (long packedPosition : village.heldPoi) {
            BlockPos position = BlockPos.of(packedPosition);
            if (this.level.isLoaded(position)
                    && poiManager.exists(position, VillageManager.VILLAGE_POI)) {
                double distanceSquared = position.distSqr(center);
                if (distanceSquared < bestDistance) {
                    bestDistance = distanceSquared;
                    pos = position;
                }
            }
        }

        return pos;
    }

    void observe(Village village) {
        if (village.townHall() != null
                && LoadedChunks.contains(this.level, village.townHallFrame)) {
            Raid nearbyRaid = this.level.getRaids().getNearbyRaid(village.center(), 16384);
            if (nearbyRaid != null && !nearbyRaid.isOver()) {
                if (village.watchedRaid != nearbyRaid.getId()) {
                    village.watchedRaid = nearbyRaid.getId();
                    if (nearbyRaid.isStarted()) {
                        village.lastRaidDay = Calendar.day(this.level);
                    }

                    manager.ringBell(village);
                    manager.announce(
                            village,
                            manager.oneOf(
                                    Text.t(
                                            "text.townsfolk.villagemanager.raiders_are_coming_everyone_indoors_the_gu.7fa5b4"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.horns_on_the_road_raiders_get_inside_all_o.425d94"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.they_re_here_bar_the_doors_and_let_the_wat.7947f0"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.raiders_off_the_street_now.6135b5")));

                    for (TownsfolkEntity resident : village.residents()) {
                        resident.addHappiness(-10);
                    }

                    this.data.setDirty();
                }
            } else if (village.watchedRaid != -1) {
                Raid raid = this.level.getRaids().get(village.watchedRaid);
                village.watchedRaid = -1;
                if (raid != null && raid.isVictory()) {
                    manager.announce(
                            village,
                            manager.oneOf(
                                    Text.t(
                                            "text.townsfolk.villagemanager.the_raiders_have_been_driven_off_the_villa.cc292d"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.they_broke_and_ran_the_village_holds.f8bb17"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.it_s_over_the_watch_sent_them_back_down_th.5caf80"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.not_one_of_them_got_past_the_square_we_re.cd0c20")));

                    for (TownsfolkEntity resident : village.residents()) {
                        resident.addHappiness(20);
                        resident.remember(
                                Text.t(
                                        "text.townsfolk.villagemanager.we_beat_the_raiders_off_i_ll_be_telling_th.c17d67"));
                    }

                    village.record(
                            Calendar.day(this.level),
                            VillageEvent.Kind.NOTE,
                            Text.t("text.townsfolk.villagemanager.a_raid_was_beaten_off.098f1c"));
                } else if (raid != null && raid.isLoss()) {
                    manager.announce(
                            village,
                            manager.oneOf(
                                    Text.t(
                                            "text.townsfolk.villagemanager.the_raiders_have_had_their_way_with_the_vi.106fe5"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.they_took_what_they_wanted_and_went_there.a46550"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.the_village_could_not_hold_them_count_the.7abc75"),
                                    Text.t(
                                            "text.townsfolk.villagemanager.it_went_badly_it_went_very_badly.a3f3a2")));

                    for (TownsfolkEntity resident : village.residents()) {
                        resident.addHappiness(-20);
                        resident.remember(
                                Text.t(
                                        "text.townsfolk.villagemanager.the_raiders_came_through_here_we_re_still.98608d"));
                    }

                    village.record(
                            Calendar.day(this.level),
                            VillageEvent.Kind.NOTE,
                            Text.t(
                                    "text.townsfolk.villagemanager.the_village_was_overrun_by_raiders.4aeff6"));
                } else {
                    manager.announce(
                            village,
                            Text.t("text.townsfolk.villagemanager.the_raiders_have_gone.3c7bcb"));
                }

                this.data.setDirty();
            }
        }
    }
}
