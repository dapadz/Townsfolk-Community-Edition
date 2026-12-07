package com.eli.townsfolk.gametest;

import com.eli.townsfolk.entity.ModEntities;
import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.building.BuildingType;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Real renderer contact sheets on a copied validation world; development-only. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class ProfessionGallery extends Screen {
    private static int ticks;
    private static ProfessionGallery gallery;
    private final List<TownsfolkEntity> people = new ArrayList<>();
    private int page;

    private ProfessionGallery() {
        super(Component.literal("Profession outfits"));
        var level = Minecraft.getInstance().level;
        int i = 0;
        for (Profession p : Profession.values())
            if (p.assignable)
                for (int variant = 0; variant < 3; variant++) {
                    TownsfolkEntity f = ModEntities.TOWNSFOLK.get().create(level);
                    f.setUUID(new UUID(0, (long) i * 3 + variant));
                    f.setProfession(p);
                    f.setFemale(variant == 1);
                    f.setNoAi(true);
                    people.add(f);
                    if (variant == 2) i++;
                }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!Boolean.getBoolean("townsfolk.assetPreview")
                || mc.level == null
                || mc.player == null
                || mc.getOverlay() != null) return;
        if (gallery == null) {
            gallery = new ProfessionGallery();
            mc.getWindow().setWindowed(1200, 820);
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            mc.setScreen(gallery);
        }
        ticks++;
        if (ticks % 80 == 60)
            net.minecraft.client.Screenshot.grab(
                    mc.gameDirectory,
                    mc.getMainRenderTarget(),
                    m ->
                            com.eli.townsfolk.Townsfolk.LOGGER.info(
                                    "ASSET_PREVIEW {}", m.getString()));
        if (ticks % 80 == 0) {
            gallery.page++;
            if (gallery.page == 6) mc.stop();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float dt) {}

    @Override
    public void render(GuiGraphics g, int mx, int my, float dt) {
        g.fill(0, 0, width, height, 0xFF18252B);
        g.drawString(
                font,
                "Townfold · "
                        + (page < 5
                                ? "Outfits " + (page + 1) + " / 5"
                                : "Building emblems and contracts"),
                16,
                12,
                0xFFE5C77C,
                false);
        if (page < 5) {
            int columns = 7, cell = width / columns, row = (height - 52) / 3;
            for (int col = 0; col < columns; col++)
                for (int variant = 0; variant < 3; variant++) {
                    int index = page * 21 + col * 3 + variant;
                    if (index >= people.size()) continue;
                    var f = people.get(index);
                    int x = col * cell, y = 34 + variant * row;
                    g.drawCenteredString(
                            font,
                            f.getProfession().displayName(f.isFemale()),
                            x + cell / 2,
                            y,
                            0xFFE5EBDD);
                    InventoryScreen.renderEntityInInventoryFollowsMouse(
                            g,
                            x + 3,
                            y + 10,
                            x + cell - 3,
                            y + row - 4,
                            Math.min(45, row / 2),
                            .1f,
                            x + cell / 2f,
                            y + row / 2f,
                            f);
                }
        } else {
            int i = 0;
            for (BuildingType b : BuildingType.values())
                if (ModItems.EMBLEMS.containsKey(b)) {
                    int x = 16 + (i % 9) * (width - 32) / 9, y = 40 + (i / 9) * 48;
                    g.renderItem(ModItems.EMBLEMS.get(b).toStack(), x, y);
                    g.drawString(font, b.displayName, x, y + 19, 0xFFE5EBDD, false);
                    i++;
                }
            i = 0;
            for (Profession p : Profession.values())
                if (p.assignable) {
                    int x = 16 + (i % 9) * (width - 32) / 9, y = height / 2 + 32 + (i / 9) * 38;
                    g.renderItem(ModItems.CONTRACTS.get(p).toStack(), x, y);
                    g.drawString(font, p.displayName, x, y + 19, 0xFFE5EBDD, false);
                    i++;
                }
        }
    }
}
