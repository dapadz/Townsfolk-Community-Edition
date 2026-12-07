package com.eli.townsfolk.village.mission;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.VillageManager;
import com.eli.townsfolk.village.building.BuildingType;
import com.eli.townsfolk.village.community.VillageEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

/**
 * Manages the village mission list and the transitions between available, accepted and completed
 * work.
 */
public final class Missions {
    public static final int BOARD_SIZE = 4;
    private static final int LIFETIME = 7;

    private Missions() {}

    public static void refresh(ServerLevel level, Village village, long time) {
        village.missions.removeIf(
                mission ->
                        mission.paid
                                || mission.expired(time)
                                || mission.kind == Mission.Kind.AMENDS && village.notoriety <= 0);
        Mission mission2 = festival(level, village, time);
        if (mission2 != null) {
            if (village.missions.size() >= 4) {
                for (int index = 0; index < village.missions.size(); index++) {
                    if (!village.missions.get(index).isTaken()) {
                        village.missions.remove(index);
                        break;
                    }
                }
            }

            if (village.missions.size() < 4) {
                village.missions.add(mission2);
            }
        } else {
            if (village.notoriety > 0 && !hasAmends(village)) {
                Mission mission3 = amends(level, village, time);
                if (mission3 != null) {
                    if (village.missions.size() >= 4) {
                        for (int index2 = 0; index2 < village.missions.size(); index2++) {
                            Mission mission4 = village.missions.get(index2);
                            if (!mission4.isTaken() && !mission4.festival) {
                                village.missions.remove(index2);
                                break;
                            }
                        }
                    }

                    if (village.missions.size() < 4) {
                        village.missions.add(mission3);
                        return;
                    }
                }
            }

            if (village.missions.size() < 4) {
                Mission mission5 = compose(level, village, time);
                if (mission5 != null) {
                    village.missions.add(mission5);
                }
            }
        }
    }

    private static @Nullable Mission compose(ServerLevel level, Village village, long time) {
        RandomSource random = level.random;
        ArrayList<Mission.Kind> kinds =
                new ArrayList<>(
                        List.of(
                                Mission.Kind.SUPPLY,
                                Mission.Kind.BUILD,
                                Mission.Kind.DEFEND,
                                Mission.Kind.ERRAND,
                                Mission.Kind.FAVOUR));
        Collections.shuffle(kinds, new Random(random.nextLong()));
        kinds.sort(
                (kind, kind2) -> Integer.compare(showing(village, kind), showing(village, kind2)));

        for (Mission.Kind kind3 : kinds) {
            Mission mission =
                    switch (kind3) {
                        case SUPPLY -> supply(level, village, random);
                        case BUILD -> build(village, random);
                        case DEFEND -> defend(village, random);
                        case ERRAND -> errand(village, random);
                        case FAVOUR -> favour(village, random);
                        case AMENDS -> null;
                    };
            if (mission != null) {
                mission.kind = kind3;
                mission.posted = time;
                mission.expires = time + 7L;
                mission.standing = standingFor(kind3);
                return mission;
            }
        }

        return null;
    }

    static int standingFor(Mission.Kind kind) {
        return switch (kind) {
            case SUPPLY -> 3;
            case BUILD -> 6;
            case DEFEND -> 5;
            case ERRAND, FAVOUR -> 4;
            case AMENDS -> 5;
        };
    }

    private static @Nullable Mission festival(ServerLevel level, Village village, long time) {
        for (Mission mission : village.missions) {
            if (mission.festival) {
                return null;
            }
        }

        Calendar.Festival festival = null;
        long timestamp = time;

        for (int index = 0; index <= 3; index++) {
            Calendar.Festival festival2 = Calendar.festivalOn(time + index);
            if (festival2 != null) {
                festival = festival2;
                timestamp = time + index;
                break;
            }
        }

        if (festival == null) {
            return null;
        }

        record Want(Item item, Component what, int count, int each) {}

        Want want =
                switch (festival) {
                    case NEW_YEAR ->
                            new Want(
                                    Items.FIREWORK_ROCKET,
                                    Text.t(
                                            "text.townsfolk.missions.firework_rockets_for_the_midnight_bell.10022b"),
                                    8,
                                    90);
                    case EASTER ->
                            new Want(
                                    Items.EGG,
                                    Text.t(
                                            "text.townsfolk.missions.eggs_for_the_children_s_hunt.756924"),
                                    16,
                                    40);
                    case SPRING_FAIR ->
                            new Want(
                                    Items.POPPY,
                                    Text.t(
                                            "text.townsfolk.missions.poppies_to_dress_the_square.29bf56"),
                                    32,
                                    24);
                    case MIDSUMMER ->
                            new Want(
                                    Items.COAL,
                                    Text.t(
                                            "text.townsfolk.missions.coal_for_the_midsummer_bonfire.5575db"),
                                    24,
                                    34);
                    case HARVEST ->
                            new Want(
                                    Items.WHEAT,
                                    Text.t(
                                            "text.townsfolk.missions.wheat_for_the_harvest_loaves.835216"),
                                    64,
                                    20);
                    case ALL_SOULS ->
                            new Want(
                                    Items.CANDLE,
                                    Text.t("text.townsfolk.missions.candles_for_the_graves.f3c16d"),
                                    16,
                                    60);
                    case CHRISTMAS ->
                            new Want(
                                    Items.SPRUCE_LOG,
                                    Text.t(
                                            "text.townsfolk.missions.spruce_logs_for_the_yule_fire.b6af17"),
                                    16,
                                    55);
                };
        Mission mission2 = new Mission();
        mission2.kind = Mission.Kind.SUPPLY;
        mission2.festival = true;
        mission2.want = want.item();
        mission2.count = want.count();
        mission2.title =
                Text.t("text.townsfolk.missions.for_s_s.c2e138", festival.displayName, want.what());
        mission2.detail =
                Text.t(
                        "text.townsfolk.missions.wanted_for_the_day_itself_the_notice_comes.6ad9a2",
                        festival.displayName);
        mission2.reward = want.count() * want.each();
        mission2.standing = 4;
        mission2.posted = time;
        mission2.expires = timestamp;
        return mission2;
    }

    private static boolean hasAmends(Village village) {
        for (Mission mission : village.missions) {
            if (mission.kind == Mission.Kind.AMENDS && !mission.paid) {
                return true;
            }
        }

        return false;
    }

    private static @Nullable Mission amends(ServerLevel level, Village village, long time) {
        RandomSource random = level.random;
        ArrayList<Mission> list = new ArrayList<>();
        Mission mission = new Mission();
        int amount = 8 + random.nextInt(9);
        mission.title =
                Text.t(
                        "text.townsfolk.missions.restitution_s_emeralds_into_the_poor_box.364204",
                        amount);
        mission.detail =
                Text.t("text.townsfolk.missions.paid_to_the_families_of_those_this_village.1cd2f3");
        mission.want = Items.EMERALD;
        mission.count = amount;
        mission.toCoffers = true;
        mission.repute = 10 + amount / 2;
        list.add(mission);
        if (village.has(BuildingType.GRAVEYARD)) {
            Mission mission2 = new Mission();
            int amount2 = 8 + random.nextInt(9);
            mission2.title =
                    Text.t(
                            "text.townsfolk.missions.candles_for_the_graves_s_of_them.3aed9a",
                            amount2);
            mission2.detail =
                    Text.t(
                            "text.townsfolk.missions.to_be_set_on_the_graves_in_the_village_gra.29c5d0");
            mission2.want = Items.CANDLE;
            mission2.count = amount2;
            mission2.repute = 12;
            list.add(mission2);
            Mission mission3 = new Mission();
            int amount3 = 16 + random.nextInt(17);
            mission3.title =
                    Text.t(
                            "text.townsfolk.missions.cut_stone_for_headstones_s_blocks.590874",
                            amount3);
            mission3.detail =
                    Text.t(
                            "text.townsfolk.missions.the_mason_wants_it_for_headstones_plain_st.9b545d");
            mission3.want = Items.STONE;
            mission3.count = amount3;
            mission3.repute = 14;
            list.add(mission3);
            Mission mission4 = new Mission();
            mission4.title =
                    Text.t("text.townsfolk.missions.flowers_for_the_graves_24_poppies.8511da");
            mission4.detail =
                    Text.t(
                            "text.townsfolk.missions.laid_on_the_graves_of_the_village_s_dead_p.78ec0e");
            mission4.want = Items.POPPY;
            mission4.count = 24;
            mission4.repute = 9;
            list.add(mission4);
        } else {
            Mission mission5 = new Mission();
            mission5.title =
                    Text.t(
                            "text.townsfolk.missions.consecrate_ground_the_village_has_nowhere.3ac24f");
            mission5.detail =
                    Text.t(
                            "text.townsfolk.missions.mark_out_a_graveyard_an_emblem_over_its_ga.ff44dd");
            mission5.building = BuildingType.GRAVEYARD;
            mission5.repute = 25;
            list.add(mission5);
        }

        if (!village.has(BuildingType.CHURCH)) {
            Mission mission6 = new Mission();
            mission6.title =
                    Text.t(
                            "text.townsfolk.missions.raise_a_church_the_village_has_had_need_of.eef988");
            mission6.detail =
                    Text.t(
                            "text.townsfolk.missions.build_one_and_hang_the_church_emblem_over.26c3e4");
            mission6.building = BuildingType.CHURCH;
            mission6.repute = 25;
            list.add(mission6);
        }

        Mission mission7 = new Mission();
        int amount4 = 24 + random.nextInt(17);
        mission7.title =
                Text.t(
                        "text.townsfolk.missions.feed_the_parish_s_bread_for_the_storehouse.9f1b33",
                        amount4);
        mission7.detail =
                Text.t("text.townsfolk.missions.hands_were_lost_and_the_larder_shows_it_ha.b4a6ed");
        mission7.want = Items.BREAD;
        mission7.count = amount4;
        mission7.repute = 12;
        list.add(mission7);
        Mission mission8 = new Mission();
        int amount5 = 10 + random.nextInt(9);
        mission8.title =
                Text.t(
                        "text.townsfolk.missions.make_the_roads_safe_drive_off_s_monsters.cd63d2",
                        amount5);
        mission8.detail =
                Text.t("text.townsfolk.missions.travellers_stay_away_from_a_place_with_a_n.189981");
        mission8.count = amount5;
        mission8.repute = 15;
        list.add(mission8);
        if (village.countProfession(Profession.GUARD) == 0 && !village.has(BuildingType.BARRACKS)) {
            Mission mission9 = new Mission();
            mission9.title =
                    Text.t(
                            "text.townsfolk.missions.build_a_barracks_this_village_wants_a_watc.ffc5c8");
            mission9.detail =
                    Text.t(
                            "text.townsfolk.missions.build_one_and_hang_the_barracks_emblem_ove.d33014");
            mission9.building = BuildingType.BARRACKS;
            mission9.repute = 22;
            list.add(mission9);
        }

        if (list.isEmpty()) {
            return null;
        }

        Mission mission10 = list.get(random.nextInt(list.size()));
        mission10.kind = Mission.Kind.AMENDS;
        mission10.reward = mission10.toCoffers ? 0 : mission10.repute * 12;
        mission10.standing = standingFor(Mission.Kind.AMENDS);
        mission10.repute = Math.min(mission10.repute, village.notoriety);
        mission10.posted = time;
        mission10.expires = time + 7L + 7L;
        if (!Text.isEmpty(mission10.detail)) {
            mission10.detail =
                    Text.t(
                            "text.townsfolk.missions.s_clears_s_of_the_village_s_ill_repute.77dccf",
                            mission10.detail,
                            mission10.repute);
        }

        return mission10;
    }

    private static int showing(Village village, Mission.Kind kind) {
        int total = 0;

        for (Mission mission : village.missions) {
            if (mission.kind == kind) {
                total++;
            }
        }

        return total;
    }

    private static @Nullable Mission supply(
            ServerLevel level, Village village, RandomSource random) {
        record Need(Item item, Component name, int want, int each) {}

        Need[] needs =
                new Need[] {
                    new Need(Items.BREAD, Items.BREAD.getDescription(), 16, 34),
                    new Need(Items.WHEAT, Items.WHEAT.getDescription(), 32, 18),
                    new Need(Items.OAK_LOG, Items.OAK_LOG.getDescription(), 32, 18),
                    new Need(Items.COBBLESTONE, Items.COBBLESTONE.getDescription(), 48, 12),
                    new Need(Items.IRON_INGOT, Items.IRON_INGOT.getDescription(), 8, 110),
                    new Need(Items.COAL, Items.COAL.getDescription(), 16, 28),
                    new Need(Items.LEATHER, Items.LEATHER.getDescription(), 8, 55),
                    new Need(Items.WHITE_WOOL, Items.WHITE_WOOL.getDescription(), 12, 34)
                };
        ArrayList<Need> list = new ArrayList<>();

        for (Need need : needs) {
            if (village.countForSale(level, stack -> stack.is(need.item())) < need.want()) {
                list.add(need);
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        Need need2 = list.get(random.nextInt(list.size()));
        int count = Math.max(4, need2.want() / 2);
        Mission mission = new Mission();
        mission.title =
                Text.t(
                        "text.townsfolk.missions.wanted_s_s_for_the_storehouse.0b9435",
                        count,
                        need2.name());
        mission.detail =
                Text.t("text.townsfolk.missions.the_parish_larder_is_short_carry_them_here.c57bcd");
        mission.want = need2.item();
        mission.count = count;
        mission.reward = count * need2.each();
        return mission;
    }

    private static @Nullable Mission build(Village village, RandomSource random) {
        ArrayList<BuildingType> list = new ArrayList<>();

        for (Profession profession : Profession.values()) {
            BuildingType workplace = profession.workplace;
            if (workplace != null
                    && !village.has(workplace)
                    && village.countProfession(profession) > 0
                    && !list.contains(workplace)) {
                list.add(workplace);
            }
        }

        if (list.isEmpty()) {
            for (BuildingType buildingType :
                    new BuildingType[] {
                        BuildingType.STORAGE,
                        BuildingType.CHURCH,
                        BuildingType.TAVERN,
                        BuildingType.SCHOOL,
                        BuildingType.GRAVEYARD,
                        BuildingType.JAIL
                    }) {
                if (!village.has(buildingType)) {
                    list.add(buildingType);
                }
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        BuildingType buildingType2 = list.get(random.nextInt(list.size()));
        Mission mission = new Mission();
        mission.title =
                Text.t(
                        "text.townsfolk.missions.the_village_has_no_s_mark_one_out.162274",
                        buildingType2.displayName);
        mission.detail =
                Text.t(
                        "text.townsfolk.missions.build_or_claim_one_then_hang_the_s_emblem.f7b84c",
                        buildingType2.displayName);
        mission.building = buildingType2;
        mission.reward = 3000;
        return mission;
    }

    private static Mission defend(Village village, RandomSource random) {
        int amount = 6 + random.nextInt(7);
        Mission mission = new Mission();
        mission.title =
                Text.t(
                        "text.townsfolk.missions.drive_off_s_monsters_from_the_parish.8d3605",
                        amount);
        mission.detail =
                Text.t("text.townsfolk.missions.take_the_notice_first_only_kills_made_insi.9375b0");
        mission.count = amount;
        mission.reward = amount * 55;
        return mission;
    }

    private static @Nullable Mission favour(Village village, RandomSource random) {
        ArrayList<TownsfolkEntity> list = new ArrayList<>();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.isAlive()
                    && !resident.isChild()
                    && resident.getProfession() != Profession.MAYOR) {
                list.add(resident);
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        TownsfolkEntity currentResident = list.get(random.nextInt(list.size()));

        record Wish(Item item, Component name, int count, Component why) {}

        Wish[] wishs =
                new Wish[] {
                    new Wish(
                            Items.SWEET_BERRIES,
                            Text.t("text.townsfolk.missions.sweet_berries.900ea4"),
                            12,
                            Text.t(
                                    "text.townsfolk.missions.i_ve_a_craving_and_no_bush_near_enough.6d0e9d")),
                    new Wish(
                            Items.HONEYCOMB,
                            Items.HONEYCOMB.getDescription(),
                            3,
                            Text.t(
                                    "text.townsfolk.missions.there_s_a_hive_out_there_somewhere_not_in.a610e2")),
                    new Wish(
                            Items.GLOW_BERRIES,
                            Text.t("text.townsfolk.missions.glow_berries.e459bc"),
                            8,
                            Text.t(
                                    "text.townsfolk.missions.i_want_something_growing_that_doesn_t_need.7fec7a")),
                    new Wish(
                            Items.PAPER,
                            Items.PAPER.getDescription(),
                            12,
                            Text.t(
                                    "text.townsfolk.missions.i_owe_a_letter_i_ve_been_putting_off_for_a.85677b")),
                    new Wish(
                            Items.LANTERN,
                            Text.t("text.townsfolk.missions.a_lantern.0a153e"),
                            1,
                            Text.t(
                                    "text.townsfolk.missions.the_path_to_my_door_is_black_as_pitch_afte.02bf8f")),
                    new Wish(
                            Items.BOOK,
                            Text.t("text.townsfolk.missions.a_book.20c94a"),
                            1,
                            Text.t(
                                    "text.townsfolk.missions.any_book_i_ve_read_the_two_we_have.3d3d8f")),
                    new Wish(
                            Items.QUARTZ,
                            Items.QUARTZ.getDescription(),
                            6,
                            Text.t(
                                    "text.townsfolk.missions.i_saw_some_once_i_ve_wanted_a_piece_ever_s.b81830")),
                    new Wish(
                            Items.AMETHYST_SHARD,
                            Items.AMETHYST_SHARD.getDescription(),
                            4,
                            Text.t(
                                    "text.townsfolk.missions.for_no_good_reason_at_all_it_s_just_lovely.49c7f9")),
                    new Wish(
                            Items.MUSIC_DISC_CAT,
                            Text.t("text.townsfolk.missions.a_music_disc.31e9ab"),
                            1,
                            Text.t(
                                    "text.townsfolk.missions.i_heard_one_played_years_ago_and_never_for.109689")),
                    new Wish(
                            Items.SNOWBALL,
                            Items.SNOWBALL.getDescription(),
                            8,
                            Text.t(
                                    "text.townsfolk.missions.my_child_has_never_seen_it_i_d_like_them_t.337983")),
                    new Wish(
                            Items.NAUTILUS_SHELL,
                            Text.t("text.townsfolk.missions.a_nautilus_shell.d208ef"),
                            1,
                            Text.t(
                                    "text.townsfolk.missions.my_mother_had_one_on_the_sill_it_went_when.8aea1f")),
                    new Wish(
                            Items.TORCH,
                            Items.TORCH.getDescription(),
                            16,
                            Text.t(
                                    "text.townsfolk.missions.i_d_sleep_better_with_the_yard_lit.ba095e"))
                };
        Wish wish = wishs[random.nextInt(wishs.length)];
        Mission mission = new Mission();
        mission.title =
                Text.t(
                        "text.townsfolk.missions.s_asks_for_s.679839",
                        currentResident.getFullName(),
                        wish.name());
        mission.want = wish.item();
        mission.count = wish.count();
        mission.forWhom = currentResident.getUUID();
        mission.forName = currentResident.getFullName();
        mission.detail =
                Text.t(
                        "text.townsfolk.missions.s_s_pays_nothing_but_will_not_forget_it.765fe5",
                        wish.why(),
                        currentResident.getFolkName());
        mission.reward = 0;
        return mission;
    }

    private static @Nullable Mission errand(Village village, RandomSource random) {
        ArrayList<TownsfolkEntity> list = new ArrayList<>();

        for (TownsfolkEntity resident : village.residents()) {
            if (resident.isAlive()
                    && !resident.isChild()
                    && (resident.getHappiness() < 45
                            || resident.getHunger() < 45
                            || resident.inDebt())) {
                list.add(resident);
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        TownsfolkEntity currentResident = list.get(random.nextInt(list.size()));

        record Comfort(Item item, Component name, int count, int each) {}

        Comfort[] comforts =
                new Comfort[] {
                    new Comfort(
                            Items.BREAD,
                            Text.t("text.townsfolk.missions.loaves_of_bread.2ac3fd"),
                            6,
                            40),
                    new Comfort(
                            Items.COOKED_BEEF,
                            Text.t("text.townsfolk.missions.cooked_meat.767e7c"),
                            4,
                            62),
                    new Comfort(
                            Items.CAKE, Text.t("text.townsfolk.missions.a_cake.f4b8be"), 1, 280),
                    new Comfort(
                            Items.SWEET_BERRIES,
                            Text.t("text.townsfolk.missions.sweet_berries.900ea4"),
                            8,
                            30),
                    new Comfort(
                            Items.FLOWER_POT,
                            Text.t("text.townsfolk.missions.a_flower_pot.83f165"),
                            1,
                            200),
                    new Comfort(Items.BOOK, Items.BOOK.getDescription(), 2, 140)
                };
        Comfort comfort = comforts[random.nextInt(comforts.length)];
        Mission mission = new Mission();
        mission.title =
                Text.t(
                        "text.townsfolk.missions.take_s_to_s.e86ca6",
                        comfort.name(),
                        currentResident.getFullName());
        mission.want = comfort.item();
        mission.count = comfort.count();
        mission.forWhom = currentResident.getUUID();
        mission.forName = currentResident.getFullName();
        mission.detail =
                Text.t(
                        "text.townsfolk.missions.s_is_having_a_thin_time_of_it_the_parish_w.37251e",
                        currentResident.getFolkName());
        mission.reward = comfort.count() * comfort.each();
        return mission;
    }

    public static void noteKill(Village village, UUID id) {
        for (Mission mission : village.missions) {
            if (!mission.paid) {
                boolean enabled =
                        mission.kind == Mission.Kind.DEFEND
                                || mission.kind == Mission.Kind.AMENDS
                                        && mission.want == null
                                        && mission.building == null;
                if (enabled && id.equals(mission.takenBy) && mission.killed < mission.count) {
                    mission.killed++;
                }
            }
        }
    }

    public static boolean handIn(
            ServerLevel level, Village village, Mission mission, ServerPlayer player) {
        if (mission.paid || !mission.isComplete(village, player)) {
            return false;
        }

        if (mission.kind == Mission.Kind.AMENDS && village.notoriety <= 0) {
            player.displayClientMessage(
                    Text.literal(
                                    Text.t(
                                            "text.townsfolk.missions.this_village_s_name_is_already_clean_keep.af8f31"))
                            .withStyle(ChatFormatting.GOLD),
                    false);
            return false;
        }

        int count = owed(mission);
        if (mission.kind == Mission.Kind.SUPPLY
                || mission.kind == Mission.Kind.ERRAND
                || mission.kind == Mission.Kind.FAVOUR
                || mission.kind == Mission.Kind.AMENDS && mission.want != null) {
            int quantity = mission.collectFrom(player);
            if (quantity < mission.count) {
                giveBack(player, new ItemStack(mission.want, quantity));
                return false;
            }

            if (mission.kind == Mission.Kind.FAVOUR) {
                TownsfolkEntity resident = null;

                for (TownsfolkEntity currentResident : village.residents()) {
                    if (currentResident.getUUID().equals(mission.forWhom)) {
                        resident = currentResident;
                    }
                }

                if (resident == null) {
                    store(level, village, player, new ItemStack(mission.want, quantity));
                } else {
                    ItemStack stack =
                            resident.addToInventory(new ItemStack(mission.want, quantity));
                    store(level, village, player, stack);
                    resident.addHappiness(30);
                    resident.think(Thought.BLESSED, 1200);
                    resident.addRegard(player.getUUID(), 22);
                    resident.remember(
                            Text.t(
                                    "text.townsfolk.missions.s_went_and_got_me_s_i_ll_not_forget_that.e0ef6c",
                                    player.getName().getString(),
                                    (mission.want == null
                                            ? Text.t(
                                                    "text.townsfolk.missions.what_i_asked_for.107123")
                                            : mission.want.getDescription())));
                    player.displayClientMessage(
                            Text.literal(
                                            Text.t(
                                                    "text.townsfolk.missions.s_will_not_forget_this_s.76c202",
                                                    resident.getFolkName(),
                                                    resident.regardWord(player.getUUID())))
                                    .withStyle(ChatFormatting.GOLD),
                            false);
                    resident.giveKeepsake(player);
                }
            } else if (mission.kind == Mission.Kind.ERRAND) {
                TownsfolkEntity resident2 = null;

                for (TownsfolkEntity resident3 : village.residents()) {
                    if (resident3.getUUID().equals(mission.forWhom)) {
                        resident2 = resident3;
                    }
                }

                if (resident2 != null) {
                    ItemStack currentStack =
                            resident2.addToInventory(new ItemStack(mission.want, quantity));
                    resident2.addHappiness(25);
                    resident2.think(Thought.BLESSED, 1200);
                    resident2.addRegard(player.getUUID(), 12);
                    resident2.remember(
                            Text.t(
                                    "text.townsfolk.missions.s_saw_me_right_when_i_was_in_a_bad_way.a804e3",
                                    player.getName().getString()));
                    store(level, village, player, currentStack);
                } else {
                    store(level, village, player, new ItemStack(mission.want, quantity));
                }
            } else if (mission.toCoffers) {
                village.earn(level, quantity * 100);
            } else {
                int count2 = mission.want == null ? 1 : mission.want.getDefaultMaxStackSize();
                int count3 = quantity;

                while (count3 > 0) {
                    int count4 = Math.min(count3, count2);
                    store(level, village, player, new ItemStack(mission.want, count4));
                    count3 -= count4;
                }
            }
        }

        int amount = count / 100;

        while (amount > 0) {
            int count5 = Math.min(amount, Items.EMERALD.getDefaultMaxStackSize());
            giveBack(player, new ItemStack(Items.EMERALD, count5));
            amount -= count5;
        }

        village.emeraldsEarned += count / 100;
        mission.paid = true;
        village.record(
                Calendar.day(level),
                VillageEvent.Kind.NOTE,
                Text.t(
                        "text.townsfolk.missions.s_completed_s.c1afa0",
                        player.getName().getString(),
                        mission.title));
        if (mission.standing > 0) {
            int total = 0;
            ArrayList<TownsfolkEntity> residents = new ArrayList<>();

            for (TownsfolkEntity resident4 : village.residents()) {
                if (resident4.isAlive() && resident4.getProfession() == Profession.MAYOR) {
                    residents.add(resident4);
                }
            }

            if (residents.isEmpty()) {
                for (TownsfolkEntity resident5 :
                        level.getEntitiesOfClass(
                                TownsfolkEntity.class,
                                player.getBoundingBox().inflate(96.0, 32.0, 96.0),
                                resident6 ->
                                        resident6.isAlive()
                                                && resident6.getProfession() == Profession.MAYOR
                                                && village.id.equals(resident6.getVillageId()))) {
                    residents.add(resident5);
                }
            }

            for (TownsfolkEntity resident7 : residents) {
                resident7.addRegard(player.getUUID(), mission.standing);
                resident7.addHappiness(4);
                total = resident7.regard(player.getUUID());
                resident7.remember(
                        Text.t(
                                "text.townsfolk.missions.s_saw_to_the_notice_about_s.55565c",
                                player.getName().getString(),
                                mission.title));
            }

            if (residents.isEmpty()) {
                player.displayClientMessage(
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.missions.there_is_no_mayor_here_to_think_better_of.4cb642"))
                                .withStyle(ChatFormatting.GRAY),
                        false);
            }

            int count6 = Math.max(1, mission.standing / 3);

            for (TownsfolkEntity resident8 : village.residents()) {
                if (resident8.isAlive() && resident8.getProfession() != Profession.MAYOR) {
                    resident8.addRegard(player.getUUID(), count6);
                }
            }

            if (total > 0) {
                player.displayClientMessage(
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.missions.the_mayor_thinks_better_of_you_s_now_s.7110af",
                                                mission.standing,
                                                total))
                                .withStyle(ChatFormatting.AQUA),
                        false);
            }
        }

        if (mission.repute > 0) {
            int notoriety = village.notoriety;
            village.stainReputation(-mission.repute);
            int amount2 = notoriety - village.notoriety;
            if (amount2 > 0) {
                for (TownsfolkEntity resident9 : village.residents()) {
                    if (resident9.isAlive()) {
                        resident9.addRegard(player.getUUID(), 4);
                        resident9.addHappiness(6);
                    }
                }

                var message =
                        village.notoriety == 0
                                ? Text.t(
                                        "text.townsfolk.missions.the_village_s_name_is_clean_again.3c0bf6")
                                : Text.t(
                                        "text.townsfolk.missions.ill_repute_s_to_s.7fc265",
                                        notoriety,
                                        village.notoriety);
                VillageManager.get(level)
                        .announce(
                                village,
                                Text.t(
                                        "text.townsfolk.missions.s_has_made_amends_s.1cdb90",
                                        player.getName().getString(),
                                        message));
                player.displayClientMessage(
                        Text.literal(
                                        Text.t(
                                                "text.townsfolk.missions.amends_made_s_ill_repute_cleared_s.9ac58d",
                                                amount2,
                                                (village.notoriety == 0
                                                        ? Text.t(
                                                                "text.townsfolk.missions.the_village_s_name_is_clean.91f3e5")
                                                        : Text.t(
                                                                "text.townsfolk.missions.s_still_stands_against_this_place.ca6655",
                                                                village.notoriety))))
                                .withStyle(ChatFormatting.GOLD),
                        false);
                village.record(
                        Calendar.day(level),
                        VillageEvent.Kind.NOTE,
                        Text.t(
                                "text.townsfolk.missions.ill_repute_eased_s_to_s.124a27",
                                notoriety,
                                village.notoriety));
            }
        }

        return true;
    }

    public static int owed(Mission mission) {
        return mission.reward <= 0 ? 0 : Math.max(1, (mission.reward + 100 - 1) / 100) * 100;
    }

    private static void store(
            ServerLevel level, Village village, ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty()) {
            ItemStack currentStack = village.deposit(level, stack);
            giveBack(player, currentStack);
        }
    }

    private static void giveBack(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty()) {
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        }
    }
}
