package com.eli.townsfolk.client;

import com.eli.townsfolk.client.screen.book.VillageOverviewScreen;
import com.eli.townsfolk.network.resident.ResidentRoutePayload;
import com.eli.townsfolk.text.Text;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Projects the selected resident's route into the world for inspection. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class ResidentRoutePreview {
    private static ClientLevel world;
    private static long[] points;
    private static int ticks;
    private static boolean projected;

    static long[] worldRoute() {
        return projected && ticks > 0 && world == Minecraft.getInstance().level ? points : null;
    }

    private ResidentRoutePreview() {}

    public static void receive(ResidentRoutePayload route) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        world = client.level;
        points = route.points();
        ticks = points.length == 0 ? 0 : 160;
        projected = !(client.screen instanceof VillageOverviewScreen);
        if (client.screen instanceof VillageOverviewScreen screen) {
            projected = screen.showResidentRoute(route);
            if (projected) client.setScreen(null);
        } else if (points.length == 0)
            client.player.displayClientMessage(Text.t("village.upgrade.ui.no_route"), true);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (world == null) return;
        var client = Minecraft.getInstance();
        if (world != client.level || client.player == null || ticks <= 0) {
            world = null;
            points = null;
            return;
        }
        ticks--;
    }
}
