package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.TownsfolkConfig;
import com.eli.townsfolk.entity.Crime;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;

/**
 * Warnings are local to a particular establishment. An argument alone is never a criminal charge.
 */
public final class VenueDisputes {
    private static final String RECORDS = "townsfolk:venue_warnings";

    private VenueDisputes() {}

    private static String key(TownsfolkEntity guest, Building venue) {
        return guest.level().dimension().location() + "/" + venue.framePos.asLong();
    }

    public static boolean banned(TownsfolkEntity guest, Building venue) {
        var data = guest.getPersistentData();
        if (!data.contains(RECORDS)) return false;
        long until = data.getCompound(RECORDS).getCompound(key(guest, venue)).getLong("Until");
        return until > 0 && until > Calendar.day(guest.level());
    }

    /** Returns the number of days barred. A second minor incident only bars this evening. */
    static int warn(TownsfolkEntity guest, Building venue, boolean serious) {
        var data = guest.getPersistentData();
        CompoundTag records = data.getCompound(RECORDS);
        String key = key(guest, venue);
        long day = Calendar.day(guest.level());
        records.getAllKeys()
                .removeIf(
                        k -> {
                            var entry = records.getCompound(k);
                            return !entry.getBoolean("Disorder")
                                    && entry.getLong("Until") <= day
                                    && entry.getLong("Day") < day;
                        });
        var entry = records.getCompound(key);
        if (entry.getLong("Until") > day) return (int) (entry.getLong("Until") - day);
        int days =
                serious
                        ? entry.getBoolean("Disorder") ? 7 : 3
                        : entry.contains("Day") && entry.getLong("Day") == day ? 1 : 0;
        entry.putLong("Day", day);
        entry.putLong("Until", day + days);
        if (serious) entry.putBoolean("Disorder", true);
        records.put(key, entry);
        data.put(RECORDS, records);
        return days;
    }

    static int risk(TownsfolkEntity guest, TownsfolkEntity peer) {
        int grudge = guest.grudge(peer.getUUID());
        int drunk = VenueBehavior.intoxication(guest);
        int temper =
                switch (guest.getPersonality()) {
                    case GRUMPY -> 7;
                    case BOLD -> 3;
                    case SHY, DEVOUT, GENEROUS -> -5;
                    default -> 0;
                };
        return Math.clamp(
                temper
                        + grudge / 3
                        + Math.max(0, drunk - 20) / 3
                        + Math.max(0, 40 - guest.getHappiness()) / 5
                        - guest.friendship(peer.getUUID()) / 4,
                0,
                55);
    }

    public static boolean argue(
            ServerLevel level,
            Village village,
            Building venue,
            TownsfolkEntity guest,
            TownsfolkEntity peer) {
        if (!venue.type.isVenue()
                || venue.type == BuildingType.FAMILY_INN
                || guest.isChild()
                || peer.isChild()
                || guest.isRelatedTo(peer)
                || peer.getUUID().equals(guest.getSpouse())
                || guest.isWanted()
                || peer.isWanted()
                || banned(guest, venue)
                || banned(peer, venue)
                || !guest.isResident()
                || !peer.isResident()) return false;
        int risk = risk(guest, peer);
        if (risk == 0 || guest.getRandom().nextInt(100) >= risk) return false;

        peer.addFriendship(guest.getUUID(), -4);
        guest.addFriendship(peer.getUUID(), -4);
        peer.addGrudge(guest.getUUID(), 8);
        guest.addGrudge(peer.getUUID(), 4);
        guest.addHappiness(-4);
        peer.addHappiness(-4);
        guest.remember(Text.t("village.leisure.argument", peer.getFullName()));
        peer.remember(Text.t("village.leisure.argument", guest.getFullName()));
        level.sendParticles(
                ParticleTypes.ANGRY_VILLAGER,
                guest.getX(),
                guest.getEyeY() + .3,
                guest.getZ(),
                3,
                .2,
                .2,
                .2,
                0);

        boolean disorder =
                TownsfolkConfig.crimeEnabled()
                        && village.crimeAllowedToday(Calendar.day(level))
                        && (VenueBehavior.intoxication(guest) >= 51
                                || guest.grudge(peer.getUUID()) >= 55)
                        && guest.getRandom().nextInt(100) < risk;
        int days = warn(guest, venue, disorder);
        if (days > 0) {
            var place =
                    venue.customName().isBlank()
                            ? venue.type.displayName
                            : net.minecraft.network.chat.Component.literal(venue.customName());
            var notice =
                    days == 1
                            ? Text.t("village.leisure.barred_tonight", guest.getFullName(), place)
                            : Text.t(
                                    "village.leisure.barred_days",
                                    guest.getFullName(),
                                    place,
                                    days);
            village.record(Calendar.day(level), VillageEvent.Kind.NOTE, notice);
            guest.remember(notice);
        }
        // A bouncer can break up a disturbance only if present in this hall. A blocked intervention
        // times out.
        var response =
                disorder
                        ? BouncerWorkGoal.Response.EJECT
                        : days > 0 ? BouncerWorkGoal.Response.EXIT : BouncerWorkGoal.Response.WARN;
        if (!BouncerWorkGoal.call(level, venue, guest, response) && disorder) {
            boolean injury =
                    guest.distanceToSqr(peer) <= 4
                            && peer.getHealth() > 4
                            && guest.getRandom().nextBoolean()
                            && peer.hurt(level.damageSources().mobAttack(guest), 2F);
            if (injury) guest.swing(InteractionHand.MAIN_HAND);
            village.justice.reportCrime(
                    level,
                    guest,
                    injury ? peer.isAlive() ? Crime.ASSAULT : Crime.MURDER : Crime.DISORDER,
                    injury ? peer : null,
                    0,
                    guest.blockPosition());
        }
        return true;
    }
}
