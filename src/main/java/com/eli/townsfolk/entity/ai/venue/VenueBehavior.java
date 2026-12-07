package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.hospitality.LeisurePlaces;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;

/** Guest state follows the person between establishments and through world saves. */
public final class VenueBehavior {
    private static final String DRINKS = "townsfolk:evening_drinks";
    private static final int SOBER_INTERVAL = 120;

    private VenueBehavior() {}

    public static void servedMeal(TownsfolkEntity guest, Building venue) {
        TableCompany.served(guest, venue);
    }

    public static boolean canDrink(TownsfolkEntity guest) {
        return !guest.isChild()
                && !guest.isIll()
                && !guest.isJailed()
                && !guest.isUnderArrest()
                && guest.getProfession() != Profession.GUARD
                && !hangover(guest)
                && intoxication(guest) < 71;
    }

    /** One stable decision per night, so retries or venue hopping cannot reroll a guest's limit. */
    public static boolean wantsAlcohol(TownsfolkEntity guest) {
        if (!canDrink(guest)) return false;
        var state = guest.getPersistentData().getCompound(DRINKS);
        long day = Calendar.day(guest.level());
        int orders = state.getLong("Day") == day ? state.getInt("Orders") : 0;
        int roll = Math.floorMod(guest.getUUID().hashCode() + day * 37, 100);
        int extra =
                switch (guest.getPersonality()) {
                    case BOLD, IDLE -> 15;
                    case SHY, DEVOUT, THRIFTY -> -18;
                    default -> 0;
                };
        int limit =
                roll < 3 + extra / 6 ? 4 : roll < 10 + extra / 3 ? 3 : roll < 38 + extra ? 2 : 1;
        return orders < limit;
    }

    /** Used before the walk and again by the server before charging the order. */
    public static boolean canServe(TownsfolkEntity guest, Building venue) {
        if (intoxication(guest) >= 71 || needsRest(guest) || VenueDisputes.banned(guest, venue))
            return false;
        if (!guest.isChild()) return true;
        if (venue.type != BuildingType.FAMILY_INN
                || Math.floorMod(guest.level().getDayTime(), 24000L) >= 13000
                || !(guest.level() instanceof ServerLevel level)) return false;
        return LeisurePlaces.booked(level, venue, guest.getMotherId())
                || LeisurePlaces.booked(level, venue, guest.getFatherId());
    }

    public static int intoxication(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (!data.contains(DRINKS)) return 0;
        var state = data.getCompound(DRINKS);
        long elapsed = Math.max(0, guest.level().getGameTime() - state.getLong("At"));
        return (int) Math.max(0, state.getInt("Level") - elapsed / SOBER_INTERVAL);
    }

    public static boolean needsRest(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (!data.contains(DRINKS)) return false;
        var state = data.getCompound(DRINKS);
        return state.getInt("Peak") >= 91
                && Calendar.day(guest.level()) == state.getLong("Day")
                && intoxication(guest) > 0;
    }

    public static boolean hangover(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (!data.contains(DRINKS)) return false;
        var state = data.getCompound(DRINKS);
        return state.getInt("Peak") >= 51
                && Calendar.day(guest.level()) == state.getLong("Day") + 1
                && Math.floorMod(guest.level().getDayTime(), 24000L) < 4000;
    }

    public static Component status(TownsfolkEntity guest) {
        if (hangover(guest)) return Text.t("village.leisure.hangover");
        int strength = intoxication(guest);
        if (strength < 11) return Component.empty();
        return Text.t(
                strength >= 91
                        ? "village.leisure.escort_home"
                        : strength >= 71
                                ? "village.leisure.refused"
                                : strength >= 51
                                        ? "village.leisure.drunk"
                                        : strength >= 31
                                                ? "village.leisure.tipsy"
                                                : "village.leisure.relaxed",
                strength);
    }

    /** Consume only an actual, paid drink, once, at the beginning of the animation. */
    public static void consume(TownsfolkEntity guest, ItemStack drink) {
        if (drink.isEmpty() || DrinkProduction.alcohol(drink) && !canDrink(guest)) return;
        guest.feed(3);
        if (!DrinkProduction.alcohol(drink)) {
            guest.addHappiness(4);
            return;
        }
        int units = DrinkProduction.beer(drink) ? 22 : DrinkProduction.wine(drink) ? 34 : 43;
        int strength = Math.min(100, intoxication(guest) + units);
        long day = Calendar.day(guest.level());
        var data = guest.getPersistentData();
        var state = data.getCompound(DRINKS);
        if (state.getLong("Day") != day) state = new CompoundTag();
        int peak = state.getInt("Peak");
        state.putLong("At", guest.level().getGameTime());
        state.putLong("Day", day);
        state.putInt("Orders", 1 + state.getInt("Orders"));
        state.putInt("Level", strength);
        state.putInt("Peak", Math.max(peak, strength));
        data.put(DRINKS, state);
        guest.addHappiness(strength < 51 ? 4 : strength >= 71 ? -6 : -2);
        if (strength >= 71) guest.remember(status(guest));
    }

    /**
     * Called once a second. Elapsed game time works across unloads, the village calendar handles
     * skipped nights.
     */
    public static void tick(TownsfolkEntity guest) {
        var data = guest.getPersistentData();
        if (!data.contains(DRINKS)) return;
        var state = data.getCompound(DRINKS);
        long days = Calendar.day(guest.level()) - state.getLong("Day");
        if (days > 0) {
            if (!hangover(guest)) {
                data.remove(DRINKS);
                return;
            }
            if (!state.getBoolean("Morning")) {
                state.putBoolean("Morning", true);
                state.putInt("Level", 0);
                guest.addHappiness(state.getInt("Peak") >= 71 ? -10 : -5);
                guest.remember(Text.t("village.leisure.hangover"));
            }
        } else if (intoxication(guest) < 51) return;
        if (!guest.isSleeping() && !guest.hasEffect(MobEffects.MOVEMENT_SLOWDOWN))
            guest.addEffect(
                    new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0, true, false));
    }
}
