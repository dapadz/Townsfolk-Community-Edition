package com.eli.townsfolk.client;

import com.eli.townsfolk.client.screen.MayorScreen;
import com.eli.townsfolk.client.screen.MissionBoardScreen;
import com.eli.townsfolk.client.screen.TownsfolkInfoScreen;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.network.MayorDataPayload;
import com.eli.townsfolk.network.book.VillageViewPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/** Handles client events and presents information received from the server. */
public final class ClientHooks {
    private ClientHooks() {}

    public static void openInfoScreen(TownsfolkEntity resident) {
        Minecraft.getInstance().setScreen(new TownsfolkInfoScreen(resident));
    }

    public static void receiveSurvey(net.minecraft.nbt.CompoundTag data) {
        if (data == null) return;
        if (data.hasUUID("debugVillage")) {
            VillageDebugOverlay.receive(data);
            return;
        }
        SurveyOverlay.receive(data);
        if (data.contains("surveyWalk")) return;
        var client = Minecraft.getInstance();
        if (data.getBoolean("pin")) {
            client.setScreen(null);
        } else if (data.getBoolean("clear")) {
            if (client.screen
                    instanceof com.eli.townsfolk.client.screen.survey.SurveyEditorScreen editor)
                editor.onClose();
        } else if (client.screen
                instanceof com.eli.townsfolk.client.screen.survey.SurveyEditorScreen editor) {
            editor.update(data);
        } else if (data.getBoolean("open")) {
            client.setScreen(
                    new com.eli.townsfolk.client.screen.survey.SurveyEditorScreen(
                            data, client.screen));
        }
    }

    public static void openLedger(String text) {
        Minecraft.getInstance()
                .setScreen(new com.eli.townsfolk.client.screen.book.VillageOverviewScreen(text));
    }

    private static java.util.UUID viewTransfer;
    private static String[] viewParts;
    private static int receivedParts;

    public static void receiveVillagePart(VillageViewPayload p) {
        if (!VillageViewPayload.validCount(p.count()) || p.index() < 0 || p.index() >= p.count())
            return;
        if (!p.transfer().equals(viewTransfer)) {
            viewTransfer = p.transfer();
            viewParts = new String[p.count()];
            receivedParts = 0;
        }
        if (viewParts.length != p.count() || viewParts[p.index()] != null) return;
        viewParts[p.index()] = p.part();
        if (++receivedParts != viewParts.length) return;
        String report = String.join("", viewParts);
        viewParts = null;
        viewTransfer = null;
        if (p.open()) openLedger(report);
        else {
            var data = com.google.gson.JsonParser.parseString(report).getAsJsonObject();
            if (data.has("stoneCard")) com.eli.townsfolk.client.screen.MemorialScreen.show(data);
            else if (data.has("residentMenu"))
                com.eli.townsfolk.client.screen.book.ResidentActions.receive(data);
            else if (Minecraft.getInstance().screen
                    instanceof com.eli.townsfolk.client.screen.book.VillageOverviewScreen screen)
                screen.update(data);
        }
    }

    public static void openWiki() {
        Minecraft.getInstance().setScreen(new com.eli.townsfolk.client.screen.WikiScreen(null));
    }

    public static void openMissionBoard(BlockPos pos, String text, String label) {
        var data = com.google.gson.JsonParser.parseString(label).getAsJsonObject();
        Minecraft.getInstance()
                .setScreen(
                        "gazette".equals(data.get("tab").getAsString())
                                ? new com.eli.townsfolk.client.screen.GazetteScreen(
                                        null, data.getAsJsonObject("gazette"))
                                : new MissionBoardScreen(pos, text, data));
    }

    public static void showDialogue(
            int entityId, int regard, int request, List<Component> messages) {
        if (Minecraft.getInstance().screen instanceof TownsfolkInfoScreen townsfolkInfoScreen) {
            townsfolkInfoScreen.heard(entityId, regard, request, messages);
        }
    }

    public static void openMayorScreen(MayorDataPayload payload) {
        Minecraft.getInstance().setScreen(new MayorScreen(payload));
    }
}
