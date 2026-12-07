package com.eli.townsfolk.village.community;

import com.eli.townsfolk.village.Village;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Prepares announcements for residents and players in the settlement. */
public final class VillageAnnouncements {
    private VillageAnnouncements() {}

    public static void send(
            Iterable<ServerPlayer> players, Village village, Component message, boolean overlay) {
        Set<UUID> delivered = new HashSet<>();
        for (ServerPlayer player : players)
            if (village.isInside(player.blockPosition()) && delivered.add(player.getUUID()))
                player.displayClientMessage(message.copy(), overlay);
    }
}
