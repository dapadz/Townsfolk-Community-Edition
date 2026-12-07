package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Personality;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import org.jspecify.annotations.Nullable;

/** Shares a limited selection of personal memories and opinions about local events. */
final class GossipDialogue {
    private GossipDialogue() {}

    static void gossip(
            List<Component> messages,
            RandomSource random,
            TownsfolkEntity resident,
            @Nullable Village village,
            int count) {
        ArrayList<Component> list = new ArrayList<>();
        ArrayList<Component> list2 = new ArrayList<>(resident.getMemories());
        Collections.shuffle(list2, new Random(random.nextLong()));

        for (int index = 0; index < list2.size() && list.size() < 2; index++) {
            list.add(
                    Text.t(
                            "text.townsfolk.dialogue.s_s.b893cc",
                            Dialogue.one(
                                    random,
                                    Text.t("text.townsfolk.dialogue.text.2ace62"),
                                    Text.t("text.townsfolk.dialogue.between_us.fe2143"),
                                    Text.t("text.townsfolk.dialogue.you_ll_like_this_one.fa5417"),
                                    Text.t("text.townsfolk.dialogue.here_s_a_thing.7c99ef")),
                            list2.get(index)));
        }

        if (village != null) {
            long day = Calendar.day(resident.level());
            ArrayList<VillageEvent> villageEvents = new ArrayList<>(village.recentHistory(12));
            Collections.shuffle(villageEvents, new Random(random.nextLong()));

            for (VillageEvent event : villageEvents) {
                if (list.size() >= 5) {
                    break;
                }

                long time = day - event.day;
                if (time <= 14L) {
                    var message =
                            time <= 0L
                                    ? Dialogue.one(
                                            random,
                                            Text.t("text.townsfolk.dialogue.today.24345a"),
                                            Text.t(
                                                    "text.townsfolk.dialogue.this_very_morning.009c47"),
                                            Text.t(
                                                    "text.townsfolk.dialogue.not_an_hour_ago.b2e6f0"))
                                    : (time == 1L
                                            ? Dialogue.one(
                                                    random,
                                                    Text.t(
                                                            "text.townsfolk.dialogue.yesterday.da2483"),
                                                    Text.t(
                                                            "text.townsfolk.dialogue.only_yesterday.2e0069"))
                                            : Dialogue.one(
                                                    random,
                                                    Text.t(
                                                            "text.townsfolk.dialogue.s_days_back.02280f",
                                                            time),
                                                    Text.t(
                                                            "text.townsfolk.dialogue.s_days_ago_now.fb1128",
                                                            time),
                                                    Text.t(
                                                            "text.townsfolk.dialogue.about_s_days_since.521d9e",
                                                            time)));
                    list.add(
                            Text.t(
                                    "text.townsfolk.dialogue.s_s_s.8c9322",
                                    message,
                                    event.text,
                                    opinion(random, event, resident)));
                }
            }
        }

        if (list.isEmpty()) {
            messages.add(
                    count >= 35
                            ? Dialogue.one(
                                    random,
                                    Text.t(
                                            "text.townsfolk.dialogue.nothing_to_tell_and_that_s_the_best_news_t.2b900a"),
                                    Text.t(
                                            "text.townsfolk.dialogue.quiet_as_the_grave_lately_long_may_it_last.52bd4e"),
                                    Text.t(
                                            "text.townsfolk.dialogue.not_a_thing_ask_me_again_in_a_week.0d5c36"),
                                    Text.t(
                                            "text.townsfolk.dialogue.if_anything_happens_you_ll_hear_it_from_me.bbb79a"))
                            : Dialogue.one(
                                    random,
                                    Text.t(
                                            "text.townsfolk.dialogue.i_keep_myself_to_myself.287a7f"),
                                    Text.t("text.townsfolk.dialogue.couldn_t_say.2ff3a7"),
                                    Text.t("text.townsfolk.dialogue.i_don_t_repeat_things.3c3270"),
                                    Text.t(
                                            "text.townsfolk.dialogue.ask_somebody_who_talks_more_than_i_do.324628")));
        } else {
            int quantity = count >= 70 ? list.size() : (count >= 35 ? 3 : (count >= 15 ? 2 : 1));

            for (int index2 = 0; index2 < Math.min(quantity, list.size()); index2++) {
                messages.add(list.get(index2));
            }

            if (quantity < list.size()) {
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.they_clearly_know_more_than_they_are_sayin.c6d995"),
                                Text.t(
                                        "text.townsfolk.dialogue.they_stop_themselves_and_change_the_subjec.ed8c21"),
                                Text.t(
                                        "text.townsfolk.dialogue.there_is_plainly_more_but_not_for_you.1d7d6c"),
                                Text.t(
                                        "text.townsfolk.dialogue.they_glance_about_and_decide_against_it.a95cb7")));
            }
        }
    }

    private static Component opinion(
            RandomSource random, VillageEvent event, TownsfolkEntity resident) {
        boolean enabled = resident.getPersonality() == Personality.DEVOUT;

        return switch (event.kind) {
            case WEDDING ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.a_good_match_i_thought.69d849"),
                            Text.t(
                                    "text.townsfolk.dialogue.she_could_have_done_better_but_don_t_tell.938315"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_cried_i_ll_not_pretend_i_didn_t.d4886e"),
                            Text.t(
                                    "text.townsfolk.dialogue.the_food_was_the_best_part_and_i_stand_by.5f49e5"),
                            Text.t("text.townsfolk.dialogue.about_time_the_pair_of_them.3b973e"));
            case BIRTH ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.another_mouth_but_you_can_t_be_sorry_about.e1caec"),
                            Text.t(
                                    "text.townsfolk.dialogue.loud_little_thing_healthy_though.391826"),
                            Text.t(
                                    "text.townsfolk.dialogue.the_whole_street_was_up_half_the_night_wit.7c143c"),
                            Text.t(
                                    "text.townsfolk.dialogue.image_of_the_father_poor_child.bf5058"));
            case BIRTHDAY ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.we_all_had_a_slice.f67078"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_was_cake_there_is_always_cake.c5fb6c"),
                            Text.t(
                                    "text.townsfolk.dialogue.they_don_t_look_a_day_older_which_is_a_lie.82ffee"),
                            Text.t("text.townsfolk.dialogue.made_an_evening_of_it_we_did.1d3eff"));
            case DEATH ->
                    enabled
                            ? Dialogue.one(
                                    random,
                                    Text.t("text.townsfolk.dialogue.god_rest_them.135b1d"),
                                    Text.t("text.townsfolk.dialogue.they_re_at_peace_now.72b8b5"),
                                    Text.t(
                                            "text.townsfolk.dialogue.we_said_the_words_properly_at_least.9ddd52"))
                            : Dialogue.one(
                                    random,
                                    Text.t("text.townsfolk.dialogue.sad_business.2997af"),
                                    Text.t("text.townsfolk.dialogue.too_soon_that_one.dea919"),
                                    Text.t(
                                            "text.townsfolk.dialogue.happens_to_us_all_but_still.ab3363"),
                                    Text.t(
                                            "text.townsfolk.dialogue.i_keep_expecting_to_see_them_about.8d797d"));
            case FESTIVAL ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.best_day_of_the_year_that.d6d5a5"),
                            Text.t("text.townsfolk.dialogue.i_danced_badly_but_i_danced.cd2bbc"),
                            Text.t(
                                    "text.townsfolk.dialogue.the_bard_played_till_his_fingers_gave_out.d03b29"),
                            Text.t(
                                    "text.townsfolk.dialogue.whole_village_out_you_should_have_seen_it.de1902"));
            case BUILDING ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.about_time_too.7f98fd"),
                            Text.t("text.townsfolk.dialogue.cost_a_fortune_they_say.6286e4"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_s_a_solid_piece_of_work_whatever_anyone.ebd559"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_said_it_wouldn_t_stand_it_s_standing.b8e0ca"));
            case CRIME ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.in_a_village_this_size_i_don_t_know_what_t.73c34a"),
                            Text.t(
                                    "text.townsfolk.dialogue.bolt_your_door_that_s_my_advice.5af318"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_always_said_there_was_something_off_abou.c01910"),
                            Text.t(
                                    "text.townsfolk.dialogue.we_ve_never_had_that_sort_of_thing_here_ne.e85106"));
            case NOTE ->
                    Dialogue.one(
                            random,
                            Text.t("text.townsfolk.dialogue.you_ll_have_heard.8bf190"),
                            Text.t("text.townsfolk.dialogue.everyone_s_talking_about_it.469c84"),
                            Text.t("text.townsfolk.dialogue.make_of_it_what_you_will.6fbe76"),
                            Text.t("text.townsfolk.dialogue.that_s_all_i_know_mind.9c629b"));
        };
    }
}
