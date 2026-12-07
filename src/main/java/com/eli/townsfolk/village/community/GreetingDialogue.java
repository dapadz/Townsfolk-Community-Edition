package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/**
 * Chooses a greeting based on the resident’s relationship with the visitor and current conditions.
 */
final class GreetingDialogue {
    private GreetingDialogue() {}

    static void greeting(
            List<Component> messages,
            RandomSource random,
            TownsfolkEntity resident,
            @Nullable Village village,
            int count,
            String text,
            UUID id) {
        boolean enabled = village != null && village.notoriety >= 25 && count < 15;
        if (enabled) {
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.i_ve_nothing_to_say_to_you.74bdf6"),
                            Text.t("text.townsfolk.dialogue.keep_walking_please.4fc63f"),
                            Text.t(
                                    "text.townsfolk.dialogue.we_know_what_you_did_everybody_knows.dba7dd"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_d_rather_you_weren_t_stood_so_close.043e18"),
                            Text.t("text.townsfolk.dialogue.say_your_piece_and_go.dc4744")));
            if (random.nextFloat() < 0.5F) {
                messages.add(
                        Text.t(
                                "text.townsfolk.dialogue.s_will_not_meet_your_eye.fd0e13",
                                resident.getFolkName()));
            }
        } else {
            if (resident.isChild()) {
                messages.add(
                        count >= 35
                                ? Dialogue.one(
                                        random,
                                        Text.t(
                                                "text.townsfolk.dialogue.s_are_you_staying_everyone_says_you_re_bra.536d1f",
                                                text),
                                        Text.t(
                                                "text.townsfolk.dialogue.i_saw_you_from_the_window_where_have_you_b.c164f3"),
                                        Text.t(
                                                "text.townsfolk.dialogue.mother_says_you_re_a_good_sort_is_it_true.64f84f"),
                                        Text.t(
                                                "text.townsfolk.dialogue.can_i_come_with_you_next_time_i_can_be_qui.46e2a4"),
                                        Text.t(
                                                "text.townsfolk.dialogue.i_ve_been_practising_watch_no_wait_watch_p.dd396a"))
                                : Dialogue.one(
                                        random,
                                        Text.t(
                                                "text.townsfolk.dialogue.hello_mother_says_i_m_not_to_talk_to_stran.a2caee"),
                                        Text.t(
                                                "text.townsfolk.dialogue.are_you_from_the_road_what_s_it_like_out_t.5c3dd6"),
                                        Text.t("text.townsfolk.dialogue.you_re_tall.7f8e9c"),
                                        Text.t(
                                                "text.townsfolk.dialogue.i_m_not_supposed_to_be_over_here_don_t_tel.8e8073"),
                                        Text.t(
                                                "text.townsfolk.dialogue.hello_have_you_got_a_sword_can_i_see_it.b5123d")));
            } else if (count >= 70) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.s_come_in_come_in_you_know_you_re_always_w.ac3711",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.there_you_are_i_was_saying_to_myself_this.69b670",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.well_well_the_best_face_i_ve_seen_all_week.b0568a"),
                                Text.t(
                                        "text.townsfolk.dialogue.sit_down_sit_down_i_ll_not_hear_otherwise.432959"),
                                Text.t(
                                        "text.townsfolk.dialogue.you_don_t_need_asking_twice_do_you_good_ne.d546ba")));
            } else if (count >= 50) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.good_to_see_you_again_s_things_have_been_e.496f63",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.s_i_d_hoped_you_d_come_by.da962e",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.afternoon_you_re_getting_to_be_a_fixture_r.a1ec0b"),
                                Text.t(
                                        "text.townsfolk.dialogue.ah_s_i_ve_a_minute_if_you_ve_a_minute.53409a",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.good_day_to_you_and_it_is_a_good_day_large.3ee851")));
            } else if (count >= 35) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.morning_s_keeping_well.220d0c",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.s_isn_t_it_thought_so.242fb3",
                                        text),
                                Text.t(
                                        "text.townsfolk.dialogue.afternoon_don_t_let_me_keep_you.bc31d6"),
                                Text.t("text.townsfolk.dialogue.good_to_see_you_about.a784b1"),
                                Text.t(
                                        "text.townsfolk.dialogue.you_ll_be_wanting_something_everyone_does.0cfaa5")));
            } else if (count >= 15) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t("text.townsfolk.dialogue.oh_it_s_you_afternoon.393b9c"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_know_your_face_can_t_place_the_name.f65e88"),
                                Text.t("text.townsfolk.dialogue.hm_afternoon.83dc7b"),
                                Text.t("text.townsfolk.dialogue.you_re_about_a_lot_lately.600336"),
                                Text.t("text.townsfolk.dialogue.yes_oh_hello.23a138")));
            } else if (count > 0) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t("text.townsfolk.dialogue.afternoon.c6accf"),
                                Text.t("text.townsfolk.dialogue.mm.cef522"),
                                Text.t("text.townsfolk.dialogue.yes.050359"),
                                Text.t("text.townsfolk.dialogue.was_there_something.877893"),
                                Text.t("text.townsfolk.dialogue.hello.cdb284")));
            } else {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t("text.townsfolk.dialogue.can_i_help_you.382bf3"),
                                Text.t("text.townsfolk.dialogue.you_re_not_from_here.79cfb5"),
                                Text.t("text.townsfolk.dialogue.something_you_wanted.8240d5"),
                                Text.t("text.townsfolk.dialogue.i_don_t_believe_we_ve_met.fa3581"),
                                Text.t(
                                        "text.townsfolk.dialogue.mind_yourself_round_the_carts.7f3bf1")));
            }

            if (resident.isHungry()) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.i_ll_be_honest_with_you_i_ve_not_eaten_tod.46abed"),
                                Text.t(
                                        "text.townsfolk.dialogue.you_ve_not_a_bite_on_you_have_you_i_m_not.8dbac2"),
                                Text.t(
                                        "text.townsfolk.dialogue.sorry_hard_to_think_straight_on_an_empty_s.548a1b"),
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_nothing_in_the_store_and_nothing_i.70394f")));
            } else if (resident.inDebt()) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.don_t_mind_me_it_s_been_a_hard_few_weeks_f.ccb003"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_owe_more_than_i_m_worth_just_now_it_ll_c.a60244"),
                                Text.t(
                                        "text.townsfolk.dialogue.money_s_money_and_i_ve_none_that_s_the_who.3d639d"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_d_offer_you_something_but_you_d_be_offer.86ffad")));
            } else if (resident.getHappiness() >= 80) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.can_t_complain_not_a_bit_of_it.c159c9"),
                                Text.t(
                                        "text.townsfolk.dialogue.life_s_treating_me_well_enough_to_be_suspi.43d58f"),
                                Text.t("text.townsfolk.dialogue.grand_thank_you_really.00767a"),
                                Text.t(
                                        "text.townsfolk.dialogue.best_i_ve_been_in_a_long_while.beebc7")));
            } else if (resident.getHappiness() <= 30) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.things_have_been_better_if_i_m_honest.1ffb70"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_m_tired_that_s_all_it_is_i_m_just_tired.3a693f"),
                                Text.t(
                                        "text.townsfolk.dialogue.some_weeks_you_get_through_rather_than_enj.bcabf0"),
                                Text.t(
                                        "text.townsfolk.dialogue.don_t_ask_kindly_meant_but_don_t.d93278")));
            }

            if (resident.getThought() == Thought.NEEDS_TOOL) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.i_m_stuck_for_a_tool_that_s_my_trouble_can.585530"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_ve_no_tool_to_my_name_stood_here_useless.8ad995"),
                                Text.t(
                                        "text.townsfolk.dialogue.if_you_ever_find_a_spare_one_going_think_o.64df01")));
            }

            if (count >= 70 && random.nextFloat() < 0.6F) {
                messages.add(
                        Text.t(
                                "text.townsfolk.dialogue.s_counts_you_s.8299d1",
                                resident.getFolkName(),
                                resident.regardWord(id)));
            }
        }
    }
}
