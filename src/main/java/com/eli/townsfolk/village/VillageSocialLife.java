package com.eli.townsfolk.village;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.block.PosterBlock;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WeatherGoal;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.building.Decorations;
import com.eli.townsfolk.village.community.Events;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.economy.Market;
import com.eli.townsfolk.village.economy.Pensions;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.health.Hospital;
import com.eli.townsfolk.village.mission.Missions;
import com.eli.townsfolk.world.LoadedChunks;
import java.util.ArrayList;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

/** Runs the daily social calendar and hourly announcements for villages in one level. */
final class VillageSocialLife {
    private final VillageManager manager;
    private final ServerLevel level;
    private final VillageSavedData data;
    private final VillageFestivals festivals;
    private final VillageFamilyEvents familyEvents;

    VillageSocialLife(
            VillageManager manager,
            ServerLevel level,
            VillageSavedData data,
            VillageFestivals festivals,
            VillageFamilyEvents familyEvents) {
        this.manager = manager;
        this.level = level;
        this.data = data;
        this.festivals = festivals;
        this.familyEvents = familyEvents;
    }

    void socialDay(Village village) {
        long day = Calendar.day(this.level);
        this.registerStrangers(village, day);
        if (village.lastSocialDay == day) {
            festivals.keepFestival(village, day);
            this.keepService(village, day);
            familyEvents.keepWedding(village, day);
            if (LoadedChunks.contains(this.level, village.townHallFrame))
                familyEvents.tryMarriage(village);
            familyEvents.reviewFamilies(village, day);
            this.readAgenda(village, day);
        } else if (village.townHall() != null
                && LoadedChunks.contains(this.level, village.townHallFrame)) {
            village.lastSocialDay = day;
            if (village.notoriety > 0) {
                village.stainReputation(-1);
            }

            this.settleTraits(village);
            this.birthdays(village, day);
            this.ageing(village, day);
            if (village.lastMissionDay != day && village.has(BuildingType.TOWN_HALL)) {
                village.lastMissionDay = day;
                Missions.refresh(this.level, village, day);
            }

            familyEvents.keepWedding(village, day);
            familyEvents.tryMarriage(village);
            familyEvents.reviewFamilies(village, day);
            festivals.keepFestival(village, day);
            this.keepService(village, day);
            this.rehouseMisplaced(village);
            this.sickness(village, day);
            this.dressTheVillage(village, day);
            Events.invalidate(village);
            this.readAgenda(village, day);
            this.data.setDirty();
        }
    }

    private void rehouseMisplaced(Village village) {
        var homes = village.homes();

        for (TownsfolkEntity resident : village.residents()) {
            Building building = homes.get(resident.getUUID());
            if (building != null) {
                boolean isGuard = resident.getProfession() == Profession.GUARD;
                boolean inBarracks = building.type == BuildingType.BARRACKS;
                if (inBarracks && resident.getProfession() == Profession.PENSIONER) {
                    if (village.freeHouseBeds() > 0) village.moveRetiredGuard(resident);
                } else if (isGuard != inBarracks && (isGuard || village.freeHouseBeds() > 0)) {
                    village.releaseBed(resident.getUUID());
                    resident.setHomeBed(null);
                    BlockPos pos = village.claimBed(resident);
                    if (pos != null) {
                        resident.setHomeBed(pos);
                    }

                    resident.setWorkStatus(Component.empty());
                }
            }
        }
    }

    private void sickness(Village village, long time) {
        var residents = village.residents();
        if (!residents.isEmpty()) {
            int cases = 0;

            for (TownsfolkEntity resident : residents) {
                if (resident.isIll()) {
                    cases++;
                }
            }

            for (TownsfolkEntity resident : residents) {
                if (resident.isIll()) {
                    int tendedToday = resident.getTendedToday(time - 1L);
                    int recovery = resident.constitution() / 6 + tendedToday * 5;
                    int severity = 6 + this.level.random.nextInt(6);
                    if (village.has(BuildingType.CHURCH)) {
                        severity -= 2;
                    }

                    int worsening = severity - recovery;
                    if (worsening <= 0) {
                        resident.mend(Math.min(12, -worsening + 3));
                    } else if (resident.worsen(worsening)) {
                        if (!resident.services.protectedFromFever(this.level.getDayTime())
                                && this.level.random.nextFloat() < 0.45F) {
                            village.record(
                                    time,
                                    VillageEvent.Kind.DEATH,
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_died_of_a_fever.aa7b20",
                                            resident.getFullName()));
                            manager.announce(
                                    village,
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_has_died_of_a_fever.5ec2e0",
                                            resident.getFullName()));
                            resident.hurt(
                                    this.level.damageSources().magic(),
                                    resident.getMaxHealth() * 2.0F);
                            continue;
                        }

                        resident.tend(30, time);
                    }

                    if (resident.isIll() && resident.getDaysIll(time) >= 2 && tendedToday == 0) {
                        manager.announce(
                                village,
                                Text.t(
                                        "text.townsfolk.villagemanager.s_is_no_better_and_has_had_no_callers.005491",
                                        resident.getFullName()));
                    }
                }
            }

            if (TownsfolkConfig.illnessEnabled()) {
                if (cases < Math.max(1, residents.size() / 8)) {
                    if (!(this.level.random.nextFloat() > 0.16F)) {
                        var susceptible = new ArrayList<TownsfolkEntity>();

                        for (TownsfolkEntity resident : residents) {
                            if (resident.canCatchSomething(time)
                                    && !resident.isJailed()
                                    && !Hospital.needsCare(resident)) {
                                susceptible.add(resident);
                            }
                        }

                        if (!susceptible.isEmpty()) {
                            TownsfolkEntity patient =
                                    susceptible.get(this.level.random.nextInt(susceptible.size()));

                            for (int index = 0; index < 3; index++) {
                                TownsfolkEntity candidate =
                                        susceptible.get(
                                                this.level.random.nextInt(susceptible.size()));
                                if (candidate.patientRecord.resilience(candidate)
                                        < patient.patientRecord.resilience(patient)) {
                                    patient = candidate;
                                }
                            }

                            patient.patientRecord.contract(patient, time);
                            manager.announce(
                                    village,
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_has_taken_ill.1e77a2",
                                            patient.getFullName()));
                            village.record(
                                    time,
                                    VillageEvent.Kind.NOTE,
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_has_taken_ill.1e77a2",
                                            patient.getFullName()));
                        }
                    }
                }
            }
        }
    }

    private void dressTheVillage(Village village, long time) {
        if (village.decorSweepDay != time) {
            village.decorSweepDay = time;
            Random random = new Random(village.id.getMostSignificantBits() ^ time);
            int total = 0;

            for (int index = 0; index < 8 && total < 4; index++) {
                boolean enabled =
                        switch (index % 4) {
                            case 0 -> Decorations.hangTradeSign(this.level, village, random);
                            case 1 -> Decorations.hangWashingLine(this.level, village, random);
                            case 2 -> Decorations.hangALantern(this.level, village, random);
                            default -> Decorations.dressAYard(this.level, village, random);
                        };
                if (enabled) {
                    total++;
                }
            }

            int art;
            if (Calendar.festivalOn(time) != null || Calendar.festivalOn(time + 1) != null) {
                art = PosterBlock.FESTIVAL;
            } else if (Market.isMarketDay(time) || Market.isMarketDay(time + 1)) {
                art = PosterBlock.MARKET;
            } else if (!village.justice.notices(level).isEmpty()) {
                art = PosterBlock.WANTED;
            } else if (!village.hiring.notices(level).isEmpty()) {
                art = PosterBlock.HIRING;
            } else {
                art = PosterBlock.NOTICE;
            }
            Decorations.putUpPosters(level, village, art, time, random, 3);
        }
    }

    void weatherTick(Village village) {
        boolean isRaining = this.level.isRaining();
        if (isRaining != village.raining) {
            village.raining = isRaining;
            Events.invalidate(village);
        }

        if (village.townHall() != null
                && LoadedChunks.contains(this.level, village.townHallFrame)) {
            long time = this.level.getDayTime() % 24000L;
            boolean enabled = !isRaining && time > village.workStart && time < 11000L;
            if (enabled != !village.washingIn) {
                Decorations.setWashing(this.level, village, enabled);
                if (!enabled && isRaining) {
                    for (TownsfolkEntity resident : WeatherGoal.soaked(this.level, village)) {
                        if (!resident.isChild()) {
                            resident.addHappiness(-1);
                        }
                    }
                }
            }
        }
    }

    void callTheHour(Village village) {
        long day = Calendar.day(this.level);
        int count = (int) (this.level.getDayTime() % 24000L);
        int quantity =
                count >= 15000 && count < 15100
                        ? 0
                        : (count >= 18000 && count < 18100
                                ? 1
                                : (count >= 21000 && count < 21100 ? 2 : -1));
        if (quantity >= 0) {
            if (village.hourCalledDay != day || village.hourCalledSlot != quantity) {
                village.hourCalledDay = day;
                village.hourCalledSlot = quantity;
                TownsfolkEntity resident = null;

                for (TownsfolkEntity currentResident : village.residents()) {
                    if (currentResident.getProfession() == Profession.GUARD
                            && !currentResident.isSleeping()
                            && !currentResident.isIll()
                            && !currentResident.isJailed()) {
                        resident = currentResident;
                        break;
                    }
                }

                if (resident != null) {
                    boolean enabled =
                            village.crimesToday == 0
                                    && village.entities(this.level, Monster.class).isEmpty();
                    var text = Events.clock(count);
                    manager.announce(
                            village,
                            manager.oneOf(
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_and_s.c52142",
                                            text,
                                            (enabled
                                                    ? Text.t(
                                                            "text.townsfolk.villagemanager.all_s_well.133709")
                                                    : Text.t(
                                                            "text.townsfolk.villagemanager.all_is_not_well.aadef4"))),
                                    Text.join(
                                            text,
                                            ". ",
                                            (enabled
                                                    ? Text.t(
                                                            "text.townsfolk.villagemanager.a_quiet_night.7285c1")
                                                    : Text.t(
                                                            "text.townsfolk.villagemanager.keep_your_doors_shut.39ef21"))),
                                    Text.t(
                                            "text.townsfolk.villagemanager.s_and_s.c52142",
                                            text,
                                            (enabled
                                                    ? Text.t(
                                                            "text.townsfolk.villagemanager.nothing_stirring.acac2d")
                                                    : Text.t(
                                                            "text.townsfolk.villagemanager.something_abroad_in_the_dark.d0bcfa")))));
                    this.level.playSound(
                            (Player) null,
                            resident.blockPosition(),
                            SoundEvents.VILLAGER_CELEBRATE,
                            SoundSource.NEUTRAL,
                            0.6F,
                            0.7F);
                }
            }
        }
    }

    private void readAgenda(Village village, long time) {
        if (village.lastAgendaDay != time) {
            if (village.townHall() != null
                    && LoadedChunks.contains(this.level, village.townHallFrame)) {
                if (village.crierDay == time) {
                    village.lastAgendaDay = time;
                } else if (this.level.getDayTime() % 24000L >= village.workStart + 1200L
                        || !this.hasCrier(village)) {
                    village.lastAgendaDay = time;
                    village.crierDay = time;
                    var messages = Events.agenda(this.level, village);
                    if (!messages.isEmpty()) {
                        manager.announce(
                                village,
                                Text.t(
                                        "text.townsfolk.villagemanager.today_s.a9994e",
                                        Calendar.describe(time)));

                        for (Component message : messages) {
                            manager.announce(village, Text.join("  ", message));
                        }

                        this.data.setDirty();
                    }
                }
            }
        }
    }

    private boolean hasCrier(Village village) {
        if (village.bellPos(this.level) == null) {
            return false;
        }

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.getProfession() == Profession.MAYOR
                    && !resident.isIll()
                    && !resident.isJailed()
                    && !resident.isUnderArrest()) {
                return true;
            }
        }

        return false;
    }

    private void keepService(Village village, long time) {
        if (Calendar.isSunday(time) && Calendar.festivalOn(time) == null) {
            if (village.serviceBellDay != time) {
                long timestamp = this.level.getDayTime() % 24000L;
                int[] counts = Events.serviceWindow(village);
                if (timestamp >= counts[0] && timestamp < counts[1]) {
                    village.serviceBellDay = time;
                    manager.ringBell(village);
                }
            }
        }
    }

    private void registerStrangers(Village village, long time) {
        RandomSource random = this.level.getRandom();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.getSurname().isEmpty()) {
                resident.setSurname(TownsfolkEntity.randomSurname(random));
            }

            if (resident.getBirthDay() == TownsfolkEntity.UNKNOWN_BIRTH) {
                int count = resident.isChild() ? 0 : 40 + random.nextInt(180);
                resident.setBirthDay(time - count);
            }
        }
    }

    private void settleTraits(Village village) {
        RandomSource random = this.level.getRandom();
        var residents = village.residents();

        for (TownsfolkEntity resident : residents) {
            resident.addHappiness(resident.getPersonality().moodDrift);
            resident.noteHardship(
                    resident.getPurse() < 0
                            || resident.isHungry()
                            || resident.getHappiness() < 30
                            || resident.getProfession() == Profession.UNEMPLOYED
                                    && resident.spendable() < VillageEconomy.FOOD_RESERVE);
            resident.addHappiness(Math.min(6, resident.getDecorations()));
            BlockPos favouritePlace = resident.getFavouritePlace();
            if (favouritePlace == null || !village.buildings.containsKey(favouritePlace.asLong())) {
                Building building = null;
                if (resident.getHobby().place != null) {
                    building = village.nearest(resident.getHobby().place, resident.blockPosition());
                }

                if (building == null) {
                    var list = new ArrayList<Building>();

                    for (Building site : village.buildings.values()) {
                        if (!site.type.isHousing()) {
                            list.add(site);
                        }
                    }

                    if (!list.isEmpty()) {
                        building = list.get(random.nextInt(list.size()));
                    }
                }

                resident.setFavouritePlace(building == null ? null : building.framePos);
            }

            TownsfolkEntity currentResident = null;
            int count = 20;

            for (TownsfolkEntity resident2 : residents) {
                if (resident2 != resident) {
                    if (resident2.getUUID().equals(resident.getSpouse())) {
                        currentResident = resident2;
                        break;
                    }

                    int quantity = resident.friendship(resident2.getUUID());
                    if (quantity > count) {
                        count = quantity;
                        currentResident = resident2;
                    }
                }
            }

            resident.setFavouritePerson(currentResident);
            resident.refreshTraits();
        }
    }

    private void birthdays(Village village, long time) {
        for (TownsfolkEntity resident : village.residents()) {
            long birthDay = resident.getBirthDay();
            if (birthDay != TownsfolkEntity.UNKNOWN_BIRTH
                    && birthDay < time
                    && (time - birthDay) % 96L == 0L) {
                int count = (int) ((time - birthDay) / 96L);
                resident.addHappiness(15);
                village.record(
                        time,
                        VillageEvent.Kind.BIRTHDAY,
                        Text.t(
                                "text.townsfolk.villagemanager.s_turns_s.0727c3",
                                resident.getFullName(),
                                count));
                manager.announce(
                        village,
                        Text.t(
                                "text.townsfolk.villagemanager.s_is_s_today.f33742",
                                resident.getFullName(),
                                count));
            }
        }
    }

    private void ageing(Village village, long time) {
        if (TownsfolkConfig.oldAgeEnabled()) {
            int count = TownsfolkConfig.lifespanDays();
            int quantity = Pensions.retirementAge(count);

            for (TownsfolkEntity resident : new ArrayList<>(village.residents())) {
                if (resident.isAlive() && !resident.isChild()) {
                    int ageDays = resident.getAgeDays();
                    if (ageDays >= quantity) {
                        float factor =
                                (float) (ageDays - quantity) / Math.max(1, count - quantity) * 0.1F;
                        if (resident.getHunger() < 25) {
                            factor += 0.03F;
                        }

                        if (resident.getHappiness() < 25) {
                            factor += 0.02F;
                        }

                        if (!(this.level.random.nextFloat() > Math.min(0.35F, factor))) {
                            resident.dieOfOldAge();
                        }
                    }
                }
            }
        }
    }
}
