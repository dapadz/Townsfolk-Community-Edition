package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/** Summarizes current village conditions for a conversation with a player. */
final class VillageDialogue {
    private VillageDialogue() {}

    static void village(
            List<Component> messages,
            RandomSource random,
            TownsfolkEntity resident,
            @Nullable Village village,
            int count) {
        if (village == null) {
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_only_passing_through_myself.25d531"),
                            Text.t(
                                    "text.townsfolk.dialogue.ask_somebody_who_lives_here_i_don_t.9f5bf2"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ll_be_gone_by_the_week_s_end_couldn_t_te.653ae7")));
        } else {
            int size = village.residents().size();
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.s_s_of_us_last_i_counted.fb48b2",
                                    village.name,
                                    size),
                            Text.t(
                                    "text.townsfolk.dialogue.this_is_s_small_place_s_souls.eac777",
                                    village.name,
                                    size),
                            Text.t(
                                    "text.townsfolk.dialogue.s_and_there_s_s_of_us_rattling_around_in_i.b53a64",
                                    village.name,
                                    size),
                            Text.t(
                                    "text.townsfolk.dialogue.you_re_in_s_s_of_us_and_i_know_every_one.8828db",
                                    village.name,
                                    size)));
            int quantity = village.averageHappiness();
            if (quantity >= 75) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.good_place_to_live_this_you_d_not_get_me_t.c71d75"),
                                Text.t(
                                        "text.townsfolk.dialogue.i_ve_been_elsewhere_i_came_back.ddd787"),
                                Text.t(
                                        "text.townsfolk.dialogue.people_are_content_you_can_feel_it_in_a_pl.78d35d")));
            } else if (quantity >= 50) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.it_does_well_enough_we_get_by.3c66aa"),
                                Text.t(
                                        "text.townsfolk.dialogue.nothing_to_boast_of_nothing_to_complain_of.938300"),
                                Text.t(
                                        "text.townsfolk.dialogue.it_s_a_village_it_does_what_villages_do.edf3eb")));
            } else {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.honestly_it_s_been_a_hard_season_people_ar.51928d"),
                                Text.t(
                                        "text.townsfolk.dialogue.morale_s_low_i_ll_not_pretend_otherwise.c79e44"),
                                Text.t(
                                        "text.townsfolk.dialogue.something_s_gone_out_of_the_place_lately.a31bbd")));
            }

            if (village.notoriety >= 25) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.we_ve_a_name_now_not_a_good_one_travellers.5ff9c9"),
                                Text.t(
                                        "text.townsfolk.dialogue.word_s_got_out_about_what_happens_here_nob.8ec049"),
                                Text.t(
                                        "text.townsfolk.dialogue.the_road_s_gone_quiet_you_ll_know_why_bett.f3f164")));
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_a_notice_up_about_putting_it_right.9838ed"),
                                Text.t(
                                        "text.townsfolk.dialogue.the_board_says_what_we_want_doing_do_it_an.ab907b"),
                                Text.t(
                                        "text.townsfolk.dialogue.a_name_can_be_mended_same_as_a_fence_read.61ab90")));
            } else if (village.notoriety > 0) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.we_re_nearly_clear_of_it_nearly.59ad66"),
                                Text.t(
                                        "text.townsfolk.dialogue.folk_are_starting_to_stop_here_again_slowl.2889d4"),
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_one_more_notice_on_the_board_about.5fe57b")));
            }

            if (village.coffers < 800 && random.nextFloat() < 0.7F) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.the_parish_purse_is_near_empty_if_you_want.577873"),
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_no_money_in_the_coffers_the_mayor.a1bdb4"),
                                Text.t(
                                        "text.townsfolk.dialogue.we_re_broke_somebody_had_to_say_it.394dce")));
            }

            if (!village.missions.isEmpty() && random.nextFloat() < 0.7F) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_work_up_on_the_board_if_you_re_aft.9e1d82"),
                                Text.t(
                                        "text.townsfolk.dialogue.read_the_notices_somebody_always_wants_som.d1d489"),
                                Text.t(
                                        "text.townsfolk.dialogue.the_board_s_got_a_few_things_on_it_pays_to.d67b78")));
            }

            long day = Calendar.day(resident.level());
            Calendar.Festival festival =
                    Calendar.festivalOn(day) != null
                            ? Calendar.festivalOn(day)
                            : Calendar.festivalOn(day + 1L);
            if (festival != null) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.and_s_is_upon_us_you_ll_stay_for_it.8f1f76",
                                        festival.displayName),
                                Text.t(
                                        "text.townsfolk.dialogue.s_and_not_before_time_the_whole_village_tu.2dcab7",
                                        festival.displayName),
                                Text.t(
                                        "text.townsfolk.dialogue.we_ve_s_on_don_t_you_dare_miss_it.dd9f7e",
                                        festival.displayName)));
            }

            if (village.weddingDay == day) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.there_s_a_wedding_today_s_and_s_half_the_v.93d153",
                                        village.weddingGroomName,
                                        village.weddingBrideName),
                                Text.t(
                                        "text.townsfolk.dialogue.s_is_marrying_s_this_afternoon_about_time.af5ab0",
                                        village.weddingGroomName,
                                        village.weddingBrideName),
                                Text.t(
                                        "text.townsfolk.dialogue.wedding_today_s_and_s_i_ve_been_looking_fo.71eb03",
                                        village.weddingGroomName,
                                        village.weddingBrideName)));
            }

            if (count < 15) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.they_are_polite_but_they_do_not_know_you_w.5b3701"),
                                Text.t(
                                        "text.townsfolk.dialogue.they_stop_there_and_wait_for_you_to_go.096a78"),
                                Text.t(
                                        "text.townsfolk.dialogue.courteous_and_no_more_than_courteous.ca890e")));
            }
        }
    }
}
