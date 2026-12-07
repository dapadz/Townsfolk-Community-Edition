package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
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
        }

        if (list.isEmpty()) {
            list.add(Text.t("text.townsfolk.dialogue.text.32bd74"));
        }

        return list;
    }

    public enum Topic {
        GREETING,
        GOSSIP,
        THEMSELVES,
        VILLAGE;
    }
}
