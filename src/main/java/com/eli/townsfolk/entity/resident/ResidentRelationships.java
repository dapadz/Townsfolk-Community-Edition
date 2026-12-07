package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import org.jspecify.annotations.Nullable;

/** Maintains friendships, player regard, memories and gifts across visits and saves. */
public final class ResidentRelationships {

    private final Map<UUID, Integer> friends = new HashMap<>();
    private final Map<UUID, Integer> regard = new HashMap<>();
    private static final int REGARD_CAP = 8;
    private final List<Component> memories = new ArrayList<>();
    private static final int MEMORY_CAP = 6;
    private transient long lastTalkTick = -4611686018427387904L;
    private transient long lastSceneTick = -4611686018427387904L;
    private long lastGiftDay = -1L;
    private transient long lastNoticedAt = -4611686018427387904L;

    public void forget(UUID id) {
        this.friends.remove(id);
    }

    public int regard(UUID id) {
        return this.regard.getOrDefault(id, 0);
    }

    public void addRegard(TownsfolkEntity folk, UUID id, int count) {
        adjust(regard, id, folk.regard(id) + count, REGARD_CAP);
    }

    public Component regardWord(TownsfolkEntity folk, UUID id) {
        int count = this.regard(id);
        if (count >= 90) {
            return Text.t("text.townsfolk.townsfolkentity.family_near_enough.9ff587");
        } else if (count >= 70) {
            return Text.t("text.townsfolk.townsfolkentity.a_dear_friend.301f96");
        } else if (count >= 50) {
            return Text.t("text.townsfolk.townsfolkentity.a_good_friend.913007");
        } else if (count >= 35) {
            return Text.t("text.townsfolk.townsfolkentity.a_friend.93bb61");
        } else if (count >= 15) {
            return Text.t("text.townsfolk.townsfolkentity.somebody_i_know.f7d6a5");
        } else {
            return count > 0
                    ? Text.t("text.townsfolk.townsfolkentity.a_face_i_know.77351a")
                    : Text.t("text.townsfolk.townsfolkentity.a_stranger.ad3841");
        }
    }

    public List<Component> getMemories() {
        return this.memories;
    }

    public void remember(Component message) {
        if (message != null && !Text.isEmpty(message)) {
            this.memories.remove(message);
            this.memories.add(message);

            while (this.memories.size() > MEMORY_CAP) {
                this.memories.remove(0);
            }
        }
    }

    public void noteConversation(TownsfolkEntity folk, Player player) {
        if (!folk.level().isClientSide) {
            long lastTalkTick = folk.level().getGameTime();
            if (lastTalkTick - this.lastTalkTick >= 200L) {
                this.lastTalkTick = lastTalkTick;
                int count = this.regard(player.getUUID());
                if (count < 20) {
                    folk.addRegard(player.getUUID(), 2);
                } else if (count < 30 && folk.getRandom().nextFloat() < 0.34F) {
                    folk.addRegard(player.getUUID(), 1);
                }

                folk.addHappiness(1);
            }
        }
    }

    public boolean inRecentScene(TownsfolkEntity folk) {
        return folk.level().getGameTime() - this.lastSceneTick < 200L;
    }

    public void noteScene(TownsfolkEntity folk) {
        this.lastSceneTick = folk.level().getGameTime();
    }

    public long getLastGiftDay() {
        return this.lastGiftDay;
    }

    public void setLastGiftDay(long lastGiftDay) {
        this.lastGiftDay = lastGiftDay;
    }

    /** The gift is stable for each profession and resident, and limited to one per village day. */
    public @Nullable Component giveKeepsake(TownsfolkEntity folk, ServerPlayer player) {
        if (!folk.level().isClientSide && !folk.isChild()) {
            int count = this.regard(player.getUUID());
            if (count < 35) {
                return null;
            }

            long lastGiftDay = Calendar.day(folk.level());
            if (this.lastGiftDay == lastGiftDay) {
                return null;
            }

            boolean dearFriend = count >= 70;
            ItemStack stack = this.keepsakeFor(folk, dearFriend);
            if (stack.isEmpty()) {
                return null;
            }

            if (dearFriend) {
                stack.set(
                        DataComponents.CUSTOM_NAME,
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.townsfolkentity.s_s_s.b992f6",
                                                folk.getFolkName(),
                                                plainName(stack)))
                                .withStyle(ChatFormatting.GOLD));
                stack.set(
                        DataComponents.LORE,
                        new ItemLore(
                                List.of(
                                        Text.literal(
                                                        Text.t(
                                                                "text.townsfolk.townsfolkentity.made_by_s_of_s.39a442",
                                                                folk.getFullName(),
                                                                (folk.getVillage() != null
                                                                        ? folk.getVillage().name
                                                                        : Text.t(
                                                                                "text.townsfolk.townsfolkentity.the_village.bb6ec2"))))
                                                .withStyle(ChatFormatting.DARK_GRAY),
                                        Text.literal(
                                                        Text.t(
                                                                "text.townsfolk.townsfolkentity.a_gift_freely_given.8aa57b"))
                                                .withStyle(ChatFormatting.DARK_GRAY))));
            }

            this.lastGiftDay = lastGiftDay;
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }

            folk.addHappiness(5);
            folk.playSound(SoundEvents.VILLAGER_YES, 1.0F, 1.1F);
            if (folk.level() instanceof ServerLevel level) {
                level.sendParticles(
                        ParticleTypes.HAPPY_VILLAGER,
                        folk.getX(),
                        folk.getY() + 1.8,
                        folk.getZ(),
                        8,
                        0.3,
                        0.3,
                        0.3,
                        0.0);
            }

            folk.remember(
                    Text.t(
                            "text.townsfolk.townsfolkentity.i_gave_s_something_of_mine.459795",
                            player.getName().getString()));
            return dearFriend
                    ? Text.t(
                            "text.townsfolk.townsfolkentity.here_i_made_this_one_for_you_no_i_ll_not_h.a4e213")
                    : Text.t(
                            "text.townsfolk.townsfolkentity.go_on_take_it_it_s_only_a_little_thing.b467e1");
        } else {
            return null;
        }
    }

    private static Component plainName(ItemStack stack) {
        return stack.getItem().getDescription();
    }

    private ItemStack keepsakeFor(TownsfolkEntity folk, boolean dearFriend) {
        Random random = new Random(folk.getUUID().getLeastSignificantBits());

        return switch (folk.getProfession()) {
            case BLACKSMITH ->
                    new ItemStack(
                            dearFriend
                                    ? (random.nextBoolean() ? Items.IRON_SWORD : Items.IRON_PICKAXE)
                                    : Items.IRON_INGOT,
                            dearFriend ? 1 : 3);
            case ARTIST -> new ItemStack(dearFriend ? Items.PAINTING : Items.ITEM_FRAME, 1);
            case CHEF -> new ItemStack(dearFriend ? Items.CAKE : Items.BREAD, dearFriend ? 1 : 6);
            case BUTCHER ->
                    new ItemStack(dearFriend ? Items.COOKED_BEEF : Items.BEEF, dearFriend ? 8 : 4);
            case TAVERN_KEEPER -> new ItemStack(ModItems.MUG_OF_BEER.get(), dearFriend ? 4 : 2);
            case FARMER ->
                    new ItemStack(
                            dearFriend ? Items.GOLDEN_CARROT : Items.WHEAT, dearFriend ? 2 : 12);
            case SHEPHERD ->
                    new ItemStack(dearFriend ? Items.WHITE_WOOL : Items.MUTTON, dearFriend ? 8 : 4);
            case FISHERMAN ->
                    new ItemStack(dearFriend ? Items.FISHING_ROD : Items.COD, dearFriend ? 1 : 6);
            case LUMBERJACK ->
                    new ItemStack(dearFriend ? Items.IRON_AXE : Items.OAK_LOG, dearFriend ? 1 : 16);
            case MINER ->
                    new ItemStack(dearFriend ? Items.DIAMOND : Items.COAL, dearFriend ? 1 : 12);
            case SCHOLAR, TEACHER ->
                    new ItemStack(dearFriend ? Items.BOOK : Items.PAPER, dearFriend ? 1 : 8);
            case ENCHANTER ->
                    new ItemStack(
                            dearFriend ? Items.EXPERIENCE_BOTTLE : Items.LAPIS_LAZULI,
                            dearFriend ? 8 : 4);
            case PRIEST ->
                    new ItemStack(
                            dearFriend ? ModItems.HOLY_SYMBOL.get() : Items.WHITE_CANDLE,
                            dearFriend ? 1 : 3);
            case BARD -> new ItemStack(dearFriend ? ModItems.FLUTE.get() : Items.NOTE_BLOCK, 1);
            case TAMER -> new ItemStack(dearFriend ? Items.LEAD : Items.BONE, dearFriend ? 2 : 8);
            case GUARD ->
                    new ItemStack(
                            dearFriend ? ModItems.SPEAR.get() : Items.ARROW, dearFriend ? 1 : 16);
            case EXPLORER ->
                    new ItemStack(dearFriend ? Items.MAP : Items.TORCH, dearFriend ? 1 : 16);
            case MAYOR, TRADER -> new ItemStack(Items.EMERALD, dearFriend ? 4 : 1);
            default -> dearFriend ? new ItemStack(Items.BREAD, 4) : ItemStack.EMPTY;
        };
    }

    public int friendship(UUID id) {
        return this.friends.getOrDefault(id, 0);
    }

    public void addFriendship(TownsfolkEntity folk, UUID id, int count) {
        adjust(friends, id, folk.friendship(id) + count, 24);
    }

    /** At capacity a new relationship must be stronger than the weakest existing one. */
    private static void adjust(Map<UUID, Integer> scores, UUID id, int score, int limit) {
        int value = Math.clamp(score, 0, 100);
        if (value == 0) {
            scores.remove(id);
            return;
        }
        if (scores.size() >= limit && !scores.containsKey(id)) {
            var weakest =
                    java.util.Collections.min(scores.entrySet(), Map.Entry.comparingByValue());
            if (weakest.getValue() >= value) return;
            scores.remove(weakest.getKey());
        }
        scores.put(id, value);
    }

    /** Familiar passersby may receive a greeting at most once per minute. */
    public void noticePlayer(TownsfolkEntity folk) {
        if (!folk.isSleeping() && !folk.isChatting() && !folk.isJailed() && !folk.isUnderArrest()) {
            if (folk.getTradingPlayer() == null) {
                if (folk.level().getNearestPlayer(folk, 6.0) instanceof ServerPlayer player) {
                    if (!player.isSpectator() && !player.isCrouching()) {
                        long lastNoticedAt = folk.level().getGameTime();
                        if (lastNoticedAt - this.lastNoticedAt >= 1200L) {
                            int count = this.regard(player.getUUID());
                            if (count >= 15) {
                                this.lastNoticedAt = lastNoticedAt;
                                folk.getLookControl().setLookAt(player, 30.0F, 30.0F);
                                boolean dearFriend = count >= 70;
                                boolean friendly = count >= 35;
                                if (folk.level() instanceof ServerLevel level) {
                                    level.sendParticles(
                                            dearFriend
                                                    ? ParticleTypes.HEART
                                                    : ParticleTypes.HAPPY_VILLAGER,
                                            folk.getX(),
                                            folk.getY() + 2.1,
                                            folk.getZ(),
                                            dearFriend ? 3 : 1,
                                            0.25,
                                            0.1,
                                            0.25,
                                            0.0);
                                    if (friendly) {
                                        folk.swing(InteractionHand.MAIN_HAND);
                                        folk.playSound(
                                                SoundEvents.VILLAGER_YES,
                                                0.5F,
                                                1.0F + folk.getRandom().nextFloat() * 0.3F);
                                    }

                                    if (friendly && !(folk.getRandom().nextFloat() > 0.3F)) {
                                        var playerName = player.getName().getString();
                                        Component[] messages =
                                                dearFriend
                                                        ? new Component[] {
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.ah_s_good_to_see_you.6ce12e",
                                                                    playerName),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.there_you_are_don_t_be_a_stranger.da9b9d"),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.morning_s_mind_how_you_go.75c792",
                                                                    playerName),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.always_a_pleasure_that_one.fdaee5"),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.you_ll_come_by_later_good.b82536")
                                                        }
                                                        : new Component[] {
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.afternoon.d0f10d"),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.keeping_well_s.7ea179",
                                                                    playerName),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.mind_the_carts.f41835"),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.nice_day_for_it.16caea"),
                                                            Text.t(
                                                                    "text.townsfolk.townsfolkentity.you_re_about_early.755cbb")
                                                        };
                                        var message =
                                                messages[folk.getRandom().nextInt(messages.length)];
                                        player.displayClientMessage(
                                                Text.literal(folk.getFolkName() + ": ")
                                                        .withStyle(ChatFormatting.YELLOW)
                                                        .append(
                                                                Text.literal(message)
                                                                        .withStyle(
                                                                                ChatFormatting
                                                                                        .WHITE)),
                                                true);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(CompoundTag tag) {
        saveScores(tag, "Friends", friends);
        saveScores(tag, "Regard", regard);
        if (!this.memories.isEmpty()) {
            ListTag messages = new ListTag();

            for (Component message : this.memories) {
                messages.add(StringTag.valueOf(Text.encode(message)));
            }

            tag.put("MemoriesComponents", messages);
        }

        if (this.lastGiftDay >= 0L) {
            tag.putLong("LastGift", this.lastGiftDay);
        }
    }

    public void load(CompoundTag tag) {
        loadScores(tag, "Friends", friends);
        loadScores(tag, "Regard", regard);
        this.memories.clear();
        boolean translatedMemories = tag.contains("MemoriesComponents", 9);
        ListTag messages = tag.getList(translatedMemories ? "MemoriesComponents" : "Memories", 8);

        for (int index = 0; index < messages.size(); index++) {
            this.memories.add(
                    translatedMemories
                            ? Text.decode(messages.getString(index))
                            : Text.legacy(messages.getString(index)));
        }

        this.lastGiftDay = tag.contains("LastGift") ? tag.getLong("LastGift") : -1L;
    }

    private static void saveScores(CompoundTag tag, String name, Map<UUID, Integer> scores) {
        if (scores.isEmpty()) return;
        ListTag rows = new ListTag();
        scores.forEach(
                (id, value) -> {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("id", id);
                    row.putInt("v", value);
                    rows.add(row);
                });
        tag.put(name, rows);
    }

    private static void loadScores(CompoundTag tag, String name, Map<UUID, Integer> scores) {
        scores.clear();
        ListTag rows = tag.getList(name, Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            if (row.hasUUID("id")) scores.put(row.getUUID("id"), row.getInt("v"));
        }
    }
}
