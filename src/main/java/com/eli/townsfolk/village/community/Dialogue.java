package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.hospitality.RentalLedger;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/** Selects resident dialogue from the speaker's situation and relationships. */
public final class Dialogue {
    private Dialogue() {}

    static Component one(RandomSource random, Component... messages) {
        return messages[random.nextInt(messages.length)];
    }

    public static List<Component> speak(
            TownsfolkEntity resident, ServerPlayer player, Dialogue.Topic topic) {
        ArrayList<Component> list = new ArrayList<>();
        Village town = resident.getVillage();
        int regard = resident.regard(player.getUUID());
        String playerName = player.getName().getString();
        RandomSource random = resident.getRandom();
        switch (topic) {
            case GREETING:
                GreetingDialogue.greeting(
                        list, random, resident, town, regard, playerName, player.getUUID());
                break;
            case GOSSIP:
                GossipDialogue.gossip(list, random, resident, town, regard);
                break;
            case THEMSELVES:
                PersonalDialogue.themselves(list, random, resident, regard);
                break;
            case VILLAGE:
                VillageDialogue.village(list, random, resident, town, regard);
                break;
            case WORK:
                list.add(work(resident));
                break;
            case FAMILY:
                list.add(family(resident));
                break;
            case PLACE:
                list.add(place(resident));
        }

        if (list.isEmpty()) {
            list.add(Text.t("text.townsfolk.dialogue.text.32bd74"));
        }

        return list;
    }

    public record Exchange(Component opening, Component answer) {}

    /** Use information known to the participants without disclosing private ledger entries. */
    public static Exchange exchange(TownsfolkEntity a, TownsfolkEntity b, boolean neighbours) {
        if (b.isHungry())
            return new Exchange(Text.t("village.street.meal"), Text.t("village.street.hungry"));
        if (b.getUUID().equals(a.getSpouse()))
            return new Exchange(Text.t("village.street.home"), Text.t("village.street.together"));
        if (neighbours && a.getRandom().nextBoolean())
            return new Exchange(
                    Text.t("village.street.neighbour", b.getFolkName()),
                    Text.t("village.street.hello", a.getFolkName()));
        if (a.level().isRaining() && a.getRandom().nextBoolean())
            return new Exchange(Text.t("village.street.rain"), Text.t("village.street.shelter"));
        if (b.getFavouritePlace() != null && a.getRandom().nextBoolean())
            return new Exchange(Text.t("village.street.place"), place(b));
        if (b.isChild())
            return new Exchange(Text.t("village.street.play"), Text.t("village.street.game"));
        if (a.friendship(b.getUUID()) >= 40 && a.getRandom().nextBoolean())
            return new Exchange(
                    Text.t("village.street.friend", b.getFolkName()),
                    Text.t("village.street.reply"));
        return new Exchange(Text.t("village.street.work"), work(b));
    }

    static Component work(TownsfolkEntity speaker) {
        var job = speaker.getProfession();
        if (job == Profession.PENSIONER && speaker.getVillage() != null) {
            var former = speaker.getVillage().pensions.formerTrade(speaker.getUUID());
            if (former.assignable)
                return Text.t("village.talk.retired", former.displayName(speaker.isFemale()));
        }
        if (speaker.isChild()) return Text.t("village.talk.child");
        if (job == Profession.UNEMPLOYED) return Text.t("village.talk.seeking");
        if (job == Profession.PENSIONER) return Text.t("village.talk.rest");
        var name = job.displayName(speaker.isFemale());
        var town = speaker.getVillage();
        if (town != null) {
            var person = town.roster.get(speaker.getUUID());
            if (person != null) {
                var shop = town.hiring.workplace(person, town.homeOf(person.id));
                if (shop != null)
                    return Text.t("village.talk.shift", name, RentalLedger.name(shop));
            }
        }
        return Text.t("village.talk.job", name);
    }

    static Component family(TownsfolkEntity speaker) {
        var town = speaker.getVillage();
        if (town == null) return Text.t("village.talk.private");
        var id = speaker.getUUID();
        var partner = speaker.isMarried() ? speaker.getSpouse() : town.families.partner(id);
        var other = partner == null ? null : town.roster.get(partner);
        long children =
                town.roster.values().stream()
                        .filter(p -> id.equals(p.mother) || id.equals(p.father))
                        .count();
        if (other != null) {
            if (!speaker.isMarried()) return Text.t("village.talk.engaged", other.name);
            if (children > 0) return Text.t("village.talk.parents", other.name, children);
            return Text.t("village.talk.couple", other.name);
        }
        if (children > 0) return Text.t("village.talk.children", children);
        var person = town.roster.get(id);
        if (person != null) {
            var mother = person.mother == null ? null : town.roster.get(person.mother);
            var father = person.father == null ? null : town.roster.get(person.father);
            if (mother != null && father != null)
                return Text.t("village.talk.kin", mother.name, father.name);
        }
        return Text.t("village.talk.private");
    }

    static Component place(TownsfolkEntity speaker) {
        var town = speaker.getVillage();
        var favourite = speaker.getFavouritePlace();
        var destination =
                town == null || favourite == null ? null : town.buildings.get(favourite.asLong());
        return destination == null
                ? Text.t("village.talk.walk")
                : Text.t("village.talk.favourite", RentalLedger.name(destination));
    }

    public enum Topic {
        GREETING,
        GOSSIP,
        THEMSELVES,
        VILLAGE,
        WORK,
        FAMILY,
        PLACE;
    }
}
