package com.eli.townsfolk.client.screen.book;

import com.eli.townsfolk.client.screen.HomePickerScreen;
import com.eli.townsfolk.client.screen.TownsfolkInfoScreen;
import com.eli.townsfolk.network.book.VillageActionPayload;
import com.google.gson.JsonObject;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;

/** Connects resident profile controls to their corresponding player actions. */
public final class ResidentActions {
    private static final UUID NEARBY = new UUID(0, 0);

    private ResidentActions() {}

    public static void refresh(UUID resident) {
        PacketDistributor.sendToServer(new VillageActionPayload(NEARBY, "profile", resident, 0));
    }

    public static void pickHome(Screen parent, UUID resident) {
        UUID village = parent instanceof VillageOverviewScreen book ? book.village : NEARBY;
        Minecraft.getInstance().setScreen(new HomePickerScreen(parent, village, resident));
    }

    public static void receive(JsonObject data) {
        var screen = Minecraft.getInstance().screen;
        if ("profile".equals(BookUi.str(data, "residentMenu"))) {
            var row = data.getAsJsonObject("resident");
            if (screen instanceof TownsfolkInfoScreen profile) profile.updateProfile(row);
            else if (screen instanceof ResidentMapScreen map) map.updateProfile(row);
        } else if (screen instanceof HomePickerScreen picker) picker.update(data);
    }
}
