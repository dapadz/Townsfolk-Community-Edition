package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.Stat;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

/** Assembles a response about a resident’s mood, work and hobbies. */
final class PersonalDialogue {
    private PersonalDialogue() {}

    static void themselves(
            List<Component> messages, RandomSource random, TownsfolkEntity resident, int count) {
        Profession profession = resident.getProfession();
        if (resident.isChild()) {
            Profession[] professions =
                    new Profession[] {
                        Profession.GUARD,
                        Profession.BARD,
                        Profession.BLACKSMITH,
                        Profession.EXPLORER,
                        Profession.CHEF,
                        Profession.SCHOLAR,
                        Profession.TAMER
                    };
            Profession profession2 =
                    professions[Math.floorMod(resident.getUUID().hashCode(), professions.length)];
            var displayName = profession2.displayName;
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_still_at_school_i_m_going_to_be_s_when.82e371",
                                    displayName),
                            Text.t(
                                    "text.townsfolk.dialogue.everyone_keeps_asking_s_that_s_what.424a8a",
                                    displayName),
                            Text.t(
                                    "text.townsfolk.dialogue.school_mostly_but_i_m_going_to_be_s_so_it.84cf26",
                                    displayName),
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_going_to_be_s_i_ve_decided_and_that_s.caae62",
                                    displayName)));
        } else if (profession.isWorker()) {
            messages.add(
                    Text.t(
                            "text.townsfolk.dialogue.i_m_s_s.577c57",
                            profession.displayName(resident.isFemale()),
                            OccupationDialogue.trade(random, profession)));
        } else {
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.nothing_much_to_tell_i_keep_busy.70a391"),
                            Text.t("text.townsfolk.dialogue.me_i_m_between_things.4aa1f9"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_do_what_wants_doing_it_s_a_living_near_e.119c98"),
                            Text.t(
                                    "text.townsfolk.dialogue.ask_me_again_when_i_ve_something_to_say_fo.929ff0")));
        }

        if (resident.isMarried() && !resident.getSpouseName().isEmpty()) {
            var spouseName = resident.getSpouseName();
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.s_and_i_have_been_married_a_good_while_now.791d5c",
                                    spouseName),
                            Text.t(
                                    "text.townsfolk.dialogue.s_puts_up_with_me_that_s_the_arrangement.ac158c",
                                    spouseName),
                            Text.t(
                                    "text.townsfolk.dialogue.i_married_s_best_day_s_work_i_ever_did.829e24",
                                    spouseName),
                            Text.t(
                                    "text.townsfolk.dialogue.ask_s_they_ll_tell_you_a_different_version.009ad4",
                                    spouseName)));
        }

        if (!resident.getChildren().isEmpty()) {
            int size = resident.getChildren().size();
            var message =
                    size == 1
                            ? Text.t("text.townsfolk.dialogue.the_one_child.e762e5")
                            : Text.t("text.townsfolk.dialogue.s_children.063873", size);
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.we_ve_s_they_keep_us_honest.f7c9e0",
                                    message),
                            Text.t(
                                    "text.townsfolk.dialogue.s_i_d_not_swap_them_most_days.d77e3c",
                                    message),
                            Text.t(
                                    "text.townsfolk.dialogue.we_ve_s_and_every_one_of_them_louder_than.191a96",
                                    message),
                            Text.t(
                                    "text.townsfolk.dialogue.s_you_ll_have_seen_them_tearing_about_the.6c9e72",
                                    message)));
        }

        if (count >= 35) {
            messages.add(
                    Text.t(
                            "text.townsfolk.dialogue.s.39daf9",
                            OccupationDialogue.hobbyLine(random, resident)));
            if (random.nextFloat() < 0.7F) {
                int total = 0;
                Stat stat = Stat.STRENGTH;

                for (Stat stat2 : Stat.values()) {
                    if (resident.getStat(stat2) > total) {
                        total = resident.getStat(stat2);
                        stat = stat2;
                    }
                }

                var displayName2 = stat.displayName;
                messages.add(
                        Dialogue.one(
                                random,
                                Text.t(
                                        "text.townsfolk.dialogue.if_i_ve_a_gift_it_s_s_for_what_that_s_wort.e44f49",
                                        displayName2),
                                Text.t(
                                        "text.townsfolk.dialogue.people_say_i_ve_a_bit_of_s_about_me_i_ll_t.088a5a",
                                        displayName2),
                                Text.t(
                                        "text.townsfolk.dialogue.s_if_i_m_honest_it_s_the_one_thing_i_ve_go.ea5d1a",
                                        displayName2)));
            }

            messages.add(Text.t("text.townsfolk.dialogue.s.39daf9", moodLine(random, resident)));
        }

        if (count >= 70 && !resident.getFavouritePersonName().isEmpty()) {
            var favouritePersonName = resident.getFavouritePersonName();
            messages.add(
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.s_is_the_one_i_d_trust_with_anything_after.c48b00",
                                    favouritePersonName),
                            Text.t(
                                    "text.townsfolk.dialogue.if_anything_happened_to_me_s_would_know_wh.e627f5",
                                    favouritePersonName),
                            Text.t(
                                    "text.townsfolk.dialogue.s_and_i_go_back_further_than_either_of_us.9cd51a",
                                    favouritePersonName)));
        }
    }

    private static Component moodLine(RandomSource random, TownsfolkEntity resident) {
        return switch (resident.getPersonality()) {
            case CHEERFUL ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_never_seen_the_use_in_a_long_face.327422"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_s_always_something_worth_laughing_at.975f5b"),
                            Text.t(
                                    "text.townsfolk.dialogue.life_s_short_and_mostly_fine_that_s_my_who.d4186d"));
            case BOLD ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_d_rather_do_a_thing_badly_than_stand_abo.8108a7"),
                            Text.t(
                                    "text.townsfolk.dialogue.somebody_has_to_go_first_might_as_well_be.094542"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_never_once_regretted_being_the_first.a28f02"));
            case DEVOUT ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_go_to_the_church_it_steadies_a_person.b72686"),
                            Text.t(
                                    "text.townsfolk.dialogue.there_s_an_order_to_things_if_you_look_for.6056f4"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_say_the_words_every_week_and_i_mean_them.33332e"));
            case CURIOUS ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_want_to_know_how_everything_works_it_s_a.0f65cf"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ask_too_many_questions_you_ve_probably_n.d875c4"),
                            Text.t(
                                    "text.townsfolk.dialogue.show_me_something_i_ve_not_seen_and_you_ll.3ba5f9"));
            case SHY ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_better_with_a_job_in_my_hands_than_a_c.4148a6"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_don_t_say_much_it_s_not_unfriendliness.6e0088"),
                            Text.t(
                                    "text.townsfolk.dialogue.crowds_aren_t_for_me_two_people_is_a_crowd.90db05"));
            case GRUMPY ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_complain_i_m_told_it_s_my_defining_featu.56a0e5"),
                            Text.t(
                                    "text.townsfolk.dialogue.most_things_are_worse_than_they_were_and_i.7d524d"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_not_miserable_i_m_accurate.8e98b5"));
            case GENEROUS ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_give_more_than_i_ought_and_i_d_do_it_aga.f56fd6"),
                            Text.t(
                                    "text.townsfolk.dialogue.what_s_the_use_of_having_it_if_nobody_else.1f4aa7"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_never_been_able_to_say_no_to_anyone_i.8fb7be"));
            case THRIFTY ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_count_every_emerald_twice_and_i_ve_never.d7bc52"),
                            Text.t(
                                    "text.townsfolk.dialogue.waste_is_the_only_thing_that_really_offend.9ca56e"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_ve_money_put_by_don_t_ask_how_much.f7c89d"));
            case DILIGENT ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_finish_what_i_start_that_s_the_whole_of.12b004"),
                            Text.t(
                                    "text.townsfolk.dialogue.steady_work_done_properly_there_s_no_other.9a14e9"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_d_rather_do_one_thing_well_than_five_thi.7a0280"));
            case IDLE ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_in_no_particular_hurry_about_anything.4a4bf7"),
                            Text.t(
                                    "text.townsfolk.dialogue.it_ll_keep_till_tomorrow_most_things_do.dddb7a"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_work_when_there_s_work_i_don_t_go_lookin.ecfd5e"));
            default ->
                    Dialogue.one(
                            random,
                            Text.t(
                                    "text.townsfolk.dialogue.i_get_on_with_it_not_much_more_to_say.e8d528"),
                            Text.t(
                                    "text.townsfolk.dialogue.i_m_steady_it_s_not_exciting_but_it_s_some.6abffe"),
                            Text.t("text.townsfolk.dialogue.same_as_everyone_i_expect.cdef40"));
        };
    }
}
