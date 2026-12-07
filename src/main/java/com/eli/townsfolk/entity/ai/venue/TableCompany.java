package com.eli.townsfolk.entity.ai.venue;

import com.eli.townsfolk.component.ModComponents;
import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.SeatEntity;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.community.VillageEvent;
import com.eli.townsfolk.village.family.HouseholdStorage;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Small, mutual encounters at a table. Only receipts and gestures are ephemeral. */
public final class TableCompany {
    private static final String GIFT_DAY = "townsfolk:table_gift_day";

    private record Meal(long venue, long until) {}

    private record Turn(UUID other, long start, int delay) {}

    private static final Map<TownsfolkEntity, Meal> MEALS = new WeakHashMap<>();
    private static final Map<TownsfolkEntity, Turn> TURNS = new WeakHashMap<>();

    private TableCompany() {}

    static void served(TownsfolkEntity guest, Building venue) {
        MEALS.put(guest, new Meal(venue.framePos.asLong(), guest.level().getGameTime() + 900));
    }

    private static boolean ateHere(TownsfolkEntity guest, Building venue) {
        Meal meal = MEALS.get(guest);
        return meal != null
                && meal.venue == venue.framePos.asLong()
                && meal.until > guest.level().getGameTime();
    }

    public static void leave(TownsfolkEntity guest) {
        MEALS.remove(guest);
        TURNS.remove(guest);
        UUID id = guest.getChatPartner();
        if (id != null
                && guest.lookup(id) instanceof TownsfolkEntity peer
                && guest.getUUID().equals(peer.getChatPartner())) {
            peer.setChat(null, 0);
            TURNS.remove(peer);
        }
        if (id != null) guest.setChat(null, 0);
    }

    public static void gesture(TownsfolkEntity guest) {
        Turn turn = TURNS.get(guest);
        if (turn == null) return;
        long elapsed = guest.level().getGameTime() - turn.start;
        if (elapsed >= 100 || !turn.other.equals(guest.getChatPartner())) {
            TURNS.remove(guest);
            return;
        }
        if (!(guest.lookup(turn.other) instanceof TownsfolkEntity other)
                || other.distanceToSqr(guest) > 25) return;
        guest.getLookControl().setLookAt(other, 25, 30);
        if (elapsed % 40 == turn.delay) guest.swing(InteractionHand.MAIN_HAND);
    }

    /** Only personal, unmarked keepsakes and spare treats. Never borrow stock or spawn an item. */
    public static ItemStack give(TownsfolkEntity giver, TownsfolkEntity receiver) {
        long today = Calendar.day(giver.level());
        var data = giver.getPersistentData();
        if (giver.isChild() || data.contains(GIFT_DAY) && data.getLong(GIFT_DAY) == today)
            return ItemStack.EMPTY;
        var gift =
                giver.takeFromInventory(
                        stack ->
                                !ModComponents.isMarked(stack)
                                        && !HouseholdStorage.forRestock(stack)
                                        && !stack.has(DataComponents.CUSTOM_NAME)
                                        && (stack.is(ItemTags.SMALL_FLOWERS)
                                                || stack.getCount() > 1
                                                        && (stack.is(Items.COOKIE)
                                                                || stack.is(Items.APPLE)
                                                                || stack.is(Items.SWEET_BERRIES)))
                                        && WorkSupplies.room(
                                                receiver.inventory, stack.copyWithCount(1)),
                        1);
        if (gift.isEmpty()) return gift;
        var left = receiver.addToInventory(gift.copy());
        if (!left.isEmpty()) {
            giver.addToInventory(left);
            return ItemStack.EMPTY;
        }
        data.putLong(GIFT_DAY, today);
        return gift;
    }

    public static boolean reconcile(TownsfolkEntity a, TownsfolkEntity b) {
        if (a.grudge(b.getUUID()) == 0 && b.grudge(a.getUUID()) == 0) return false;
        a.addGrudge(b.getUUID(), -12);
        b.addGrudge(a.getUUID(), -12);
        return true;
    }

    public static void enjoy(
            ServerLevel level,
            Village village,
            Building venue,
            TownsfolkEntity a,
            TownsfolkEntity b) {
        boolean close =
                a.isRelatedTo(b)
                        || b.getUUID().equals(a.getSpouse())
                        || a.friendship(b.getUUID()) >= 25;
        int roll = a.getRandom().nextInt(100);
        boolean seated =
                a.getVehicle() instanceof SeatEntity && b.getVehicle() instanceof SeatEntity;
        boolean calm = VenueBehavior.intoxication(a) < 51 && VenueBehavior.intoxication(b) < 51;
        String action = null;
        if (calm && roll < 45 && reconcile(a, b)) {
            action = "village.leisure.made_peace";
            village.record(
                    Calendar.day(level),
                    VillageEvent.Kind.NOTE,
                    Text.t("village.leisure.peace_news", a.getFullName(), b.getFullName()));
        } else if (close && ateHere(a, venue) && ateHere(b, venue)) {
            MEALS.remove(a);
            MEALS.remove(b);
            action = "village.leisure.dinner";
        } else if (calm && close && roll < (a.getPersonality() == Personality.GENEROUS ? 60 : 20)) {
            ItemStack gift = give(a, b);
            if (!gift.isEmpty()) {
                a.remember(
                        Text.t("village.leisure.gift_given", b.getFullName(), gift.getHoverName()));
                b.remember(
                        Text.t(
                                "village.leisure.gift_received",
                                a.getFullName(),
                                gift.getHoverName()));
                a.swing(InteractionHand.MAIN_HAND);
                b.addHappiness(5);
                a.addFriendship(b.getUUID(), 2);
                b.addFriendship(a.getUUID(), 4);
                level.sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        b.getX(),
                        b.getEyeY() + .2,
                        b.getZ(),
                        3,
                        .2,
                        .2,
                        .2,
                        0);
                return;
            }
        }
        if (action == null
                && seated
                && venue.venuePolicy.events()
                && roll < 42
                && a.distanceToSqr(b) < 12) {
            action = "village.leisure.table_game";
            TURNS.put(a, new Turn(b.getUUID(), level.getGameTime(), 5));
            TURNS.put(b, new Turn(a.getUUID(), level.getGameTime(), 25));
        }
        if (action == null) return;
        var first = Text.t(action, b.getFullName());
        var second = Text.t(action, a.getFullName());
        a.remember(first);
        b.remember(second);
        a.setWorkStatus(first);
        b.setWorkStatus(second);
        a.addHappiness(3);
        b.addHappiness(3);
        level.sendParticles(
                ParticleTypes.HAPPY_VILLAGER,
                a.getX(),
                a.getEyeY() + .2,
                a.getZ(),
                3,
                .2,
                .2,
                .2,
                0);
    }
}
