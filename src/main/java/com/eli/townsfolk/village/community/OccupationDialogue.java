package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

/** Selects profession and hobby lines while preserving the conversation’s random sequence. */
final class OccupationDialogue {
    private OccupationDialogue() {}

    static Component trade(RandomSource random, Profession profession) {
        return switch (profession) {
            case FARMER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.out_in_the_fields_from_first_light_the_vil.94b33c"),
                            Text.t(
                                    "text.townsfolk.dialogue.wheat_mostly_carrots_when_the_soil_allows.acb344"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_the_same_work_every_year_and_it_s_nev.ab0bb6"),
                            Text.t(
                                    "text.townsfolk.dialogue.break_your_back_for_a_season_and_you_get_a.6405f3"));
            case LUMBERJACK ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.timber_i_put_a_sapling_back_for_every_tree.084ef0"),
                            Text.t(
                                    "text.townsfolk.dialogue.the_woods_and_me_have_an_arrangement_i_kee.3da638"),
                            Text.t(
                                    "text.townsfolk.dialogue.felling_it_looks_simple_it_isn_t.978056"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_know_every_tree_within_a_mile_by_name_no.a6e30d"));
            case BUTCHER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_not_pretty_work_but_somebody_has_to_d.6ff1b9"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_d_rather_do_it_properly_than_leave_it_to.521e94"),
                            Text.t(
                                    "text.townsfolk.dialogue.you_d_not_eat_half_so_well_without_me_and.c0c8c8"));
            case MINER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.down_the_shaft_stone_coal_and_the_odd_bit.d9bdcf"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_dark_it_s_wet_and_i_wouldn_t_do_anyth.772cc1"),
                            Text.t(
                                    "text.townsfolk.dialogue.everything_this_village_is_built_of_i_dug.94fc08"),
                            Text.t("text.townsfolk.dialogue.found_a_diamond_once_once.89c62e"));
            case TAVERN_KEEPER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_hear_everything_that_happens_in_this_vil.611bba"),
                            Text.t(
                                    "text.townsfolk.dialogue.beer_beds_and_other_people_s_troubles_in_t.17ab57"),
                            Text.t(
                                    "text.townsfolk.dialogue.come_by_of_an_evening_everyone_does_eventu.20f60b"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_heard_every_story_in_this_parish_twic.12448d"));
            case BARD ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_play_it_doesn_t_pay_but_it_pays_for_itse.b46c85"),
                            Text.t(
                                    "text.townsfolk.dialogue.music_the_village_would_be_a_duller_place.8620c0"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ll_play_for_a_room_a_meal_or_nothing_at.f93eb7"));
            case GUARD ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_walk_the_beat_nothing_gets_past_me_on_my.2dbaab"),
                            Text.t(
                                    "text.townsfolk.dialogue.somebody_stands_between_this_place_and_the.28acee"),
                            Text.t(
                                    "text.townsfolk.dialogue.mostly_it_s_boring_the_nights_it_isn_t_it.e78948"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_never_had_to_use_the_sword_i_d_like_t.44dac9"));
            case CHEF ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_cook_give_me_raw_meat_and_wheat_and_i_ll.18061f"),
                            Text.t(
                                    "text.townsfolk.dialogue.anyone_can_burn_a_chop_i_do_rather_better.c1400c"),
                            Text.t(
                                    "text.townsfolk.dialogue.a_village_fed_is_a_village_that_doesn_t_fi.0179c9"));
            case FISHERMAN ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.the_water_and_me_have_an_understanding.96d50e"),
                            Text.t(
                                    "text.townsfolk.dialogue.some_days_the_river_gives_some_days_it_doe.431a77"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_half_work_and_half_sitting_quietly_i.020b1c"));
            case TEACHER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.somebody_has_to_teach_the_little_ones_thei.dd4ad9"),
                            Text.t(
                                    "text.townsfolk.dialogue.children_all_day_you_get_used_to_the_noise.291058"),
                            Text.t(
                                    "text.townsfolk.dialogue.half_of_them_will_forget_everything_the_ot.bf8885"));
            case BLACKSMITH ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.iron_in_tools_out_every_hoe_in_this_villag.5f6d1b"),
                            Text.t("text.townsfolk.dialogue.hot_work_honest_work.127739"),
                            Text.t(
                                    "text.townsfolk.dialogue.bring_me_iron_and_i_ll_bring_you_something.4eb0e6"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_can_tell_who_made_a_blade_by_the_look_of.8877d5"));
            case SHEPHERD ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.wool_and_milk_and_forty_sheep_who_know_my.b6cd43"),
                            Text.t(
                                    "text.townsfolk.dialogue.sheep_are_stupider_than_you_think_and_clev.e80251"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_quiet_work_suits_me_down_to_the_groun.808949"));
            case SCHOLAR ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.books_there_s_more_in_them_than_most_peopl.a4ddb8"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_read_i_copy_i_argue_with_dead_men_it_s_a.734ae3"),
                            Text.t(
                                    "text.townsfolk.dialogue.somebody_in_a_village_ought_to_know_things.393e3f"));
            case PRIEST ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_keep_the_church_and_i_try_to_keep_the_pe.3c2639"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_marry_them_i_bury_them_and_i_listen_in_b.e27c71"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_not_a_job_you_ll_have_heard_that_befo.172dfd"));
            case ENCHANTER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.strange_work_i_don_t_pretend_to_understand.a1fbc3"),
                            Text.t(
                                    "text.townsfolk.dialogue.lapis_patience_and_a_great_deal_of_nerve.84bfe5"),
                            Text.t(
                                    "text.townsfolk.dialogue.the_table_talks_not_in_words_you_get_used.cc0ee7"));
            case TAMER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.every_dog_in_this_village_passed_through_m.5354aa"),
                            Text.t(
                                    "text.townsfolk.dialogue.animals_are_straightforward_it_s_people_i.20a445"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_gentle_them_i_breed_them_and_i_find_them.de77a1"));
            case ARTIST ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.paint_dye_banners_somebody_has_to_make_the.f9c0fd"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_grind_flowers_into_colour_it_sounds_daft.87e8da"),
                            Text.t(
                                    "text.townsfolk.dialogue.nobody_needs_what_i_make_everybody_wants_i.f7634d"));
            case EXPLORER ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_go_out_and_i_come_back_with_things_that.f41dea"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_s_more_world_than_village_someone_ou.9ef006"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_been_places_that_don_t_have_names_yet.268901"));
            case MAYOR ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.somebody_has_to_keep_the_books_and_take_th.918969"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_mostly_arithmetic_and_apologising.2d7504"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_d_hand_it_to_anyone_who_asked_nobody_ask.e05a6f"));
            case TRADER ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.i_buy_and_i_sell_mostly_i_sell.ef14b2"),
                            Text.t(
                                    "text.townsfolk.dialogue.everything_has_a_price_mine_are_reasonable.f23d14"),
                            Text.t(
                                    "text.townsfolk.dialogue.if_the_village_hasn_t_got_it_i_can_get_it.91d6d7"));
            default ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.i_keep_busy.357327"),
                            Text.t("text.townsfolk.dialogue.it_s_a_living.5d4ea8"),
                            Text.t("text.townsfolk.dialogue.not_much_to_it.2afd43"));
        };
    }

    static Component hobbyLine(RandomSource random, TownsfolkEntity resident) {
        return switch (resident.getHobby()) {
            case READING ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.give_me_an_evening_and_a_book_and_i_want_f.5d9a32"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_read_everything_in_that_library_twice.e9208b"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_s_a_whole_world_in_a_book_and_it_nev.5dd367"));
            case GARDENING ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_flowers_in_every_window_i_can_reach.3db7ee"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_potter_it_s_not_farming_it_s_fussing_and.562ef5"),
                            Text.t(
                                    "text.townsfolk.dialogue.things_grow_because_somebody_bothers_i_m_t.0ba4fd"));
            case ANGLING ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_go_down_to_the_water_when_the_day_s_done.aad72d"),
                            Text.t("text.townsfolk.dialogue.never_caught_much_never_minded.82b094"),
                            Text.t(
                                    "text.townsfolk.dialogue.an_hour_by_the_river_is_worth_two_anywhere.788ed1"));
            case MUSIC ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.i_sing_badly_loudly_and_often.472f8f"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_can_t_play_a_note_but_i_know_every_tune.8b7d84"),
                            Text.t(
                                    "text.townsfolk.dialogue.music_s_the_only_thing_that_gets_the_whole.dc21bb"));
            case COOKING ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_handy_enough_over_a_fire_though_i_say.fc44e1"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_try_things_on_the_neighbours_they_ve_sur.46868b"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_s_nothing_wrong_with_an_evening_that.6c9c73"));
            case ANIMALS ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.give_me_an_hour_with_the_beasts_over_an_ho.7488b3"),
                            Text.t(
                                    "text.townsfolk.dialogue.every_dog_in_this_village_knows_me_and_hal.da4f01"),
                            Text.t(
                                    "text.townsfolk.dialogue.they_don_t_lie_to_you_that_s_the_thing_abo.2d3bcc"));
            case WOODWORK ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_whittle_my_wife_says_i_whittle_too_much.dfe91d"),
                            Text.t(
                                    "text.townsfolk.dialogue.give_me_a_knife_and_a_bit_of_wood_and_you.29b654"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_made_about_four_hundred_spoons_nobody.5f764f"));
            case WALKING ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_walk_the_bounds_of_the_parish_most_eveni.ec69fa"),
                            Text.t(
                                    "text.townsfolk.dialogue.you_see_things_on_foot_you_d_never_see_oth.8b7d57"),
                            Text.t(
                                    "text.townsfolk.dialogue.an_hour_out_past_the_last_house_clears_a_h.9f2fce"));
            case GOSSIP ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_hear_things_i_won_t_pretend_otherwise.e6a3e5"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_know_everything_that_happens_here_usuall.7058dc"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_not_nosy_i_m_well_informed_there_s_a_d.974601"));
            default ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.i_take_my_evenings_quietly.fde7e5"),
                            Text.t("text.townsfolk.dialogue.nothing_much_i_sit_mostly.3c10cd"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_no_hobby_to_speak_of_and_i_ve_stopped.62d4da"));
        };
    }
}
