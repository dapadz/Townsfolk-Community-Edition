package com.eli.townsfolk.gametest;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.block.FestivalDecorationBlock;
import com.eli.townsfolk.block.FestivalDecorationBlock.Kind;
import com.eli.townsfolk.block.FestivalDecorationBlock.Theme;
import com.eli.townsfolk.block.MarketStallBlock;
import com.eli.townsfolk.block.MarketStallBlock.Display;
import com.eli.townsfolk.block.MarketTentBlock;
import com.eli.townsfolk.block.ModBlocks;
import com.eli.townsfolk.block.PosterBlock;
import com.eli.townsfolk.block.TradeSignBlock;
import com.eli.townsfolk.block.WashingLineBlock;
import com.mojang.math.Axis;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Capture shipped block states, including the two temporary blocks without items. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public final class FurniturePreview extends Screen {
    private static final String[] FILES = {"furniture", "timber", "festivals", "details"};
    private static final String[] TITLES = {
        "Мебель для деревни", "Породы дерева", "Праздники на площади", "Детали деревни"
    };
    private static int ticks, page, countdown = 20;
    private static boolean writing;

    private FurniturePreview() {
        super(Component.literal("Townsfolk"));
    }

    @SubscribeEvent
    public static void capture(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("townsfolk.previewFurniture")) return;
        var mc = Minecraft.getInstance();
        if (mc.screen == null || mc.getOverlay() != null) return;
        if (++ticks > 1200) throw new AssertionError("Could not save furniture samples");
        if (ticks == 1) {
            verify(mc);
            mc.setScreen(new FurniturePreview());
        }
        if (writing || --countdown > 0) return;
        if (page == FILES.length) {
            mc.stop();
            return;
        }
        writing = true;
        Screenshot.grab(
                mc.gameDirectory,
                FILES[page] + ".png",
                mc.getMainRenderTarget(),
                result ->
                        mc.execute(
                                () -> {
                                    Townsfolk.LOGGER.info(
                                            "FURNITURE_PREVIEW {}", result.getString());
                                    page++;
                                    countdown = 8;
                                    writing = false;
                                }));
    }

    private static void verify(Minecraft mc) {
        int count = 0;
        var missing = mc.getModelManager().getMissingModel();
        for (var entry : ModBlocks.BLOCKS.getEntries()) {
            var id = entry.getId();
            if (id.getPath().endsWith("_crop")) continue;
            var resource =
                    mc.getResourceManager()
                            .getResource(Townsfolk.id("blockstates/" + id.getPath() + ".json"))
                            .orElseThrow();
            if (resource.sourcePackId().startsWith("file/"))
                throw new AssertionError("External override for " + id);
            for (var state : entry.get().getStateDefinition().getPossibleStates()) {
                var baked = mc.getBlockRenderer().getBlockModel(state);
                if (baked == missing
                        || baked.getQuads(
                                        state, null, RandomSource.create(42), ModelData.EMPTY, null)
                                .isEmpty()) {
                    throw new AssertionError("Missing or empty baked model for " + state);
                }
                count++;
            }
        }
        Townsfolk.LOGGER.info("FURNITURE_STATES {}", count);
    }

    private void draw(
            GuiGraphics g, int x, int y, int size, int yaw, int pitch, BlockState... column) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 150);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        boolean wall =
                column[0].getBlock() instanceof com.eli.townsfolk.block.WallDecorBlock
                        || column[0].getBlock() instanceof DoorBlock;
        pose.translate(-.5, -column.length / 2., wall ? -.91 : -.5);
        for (var state : column) {
            minecraft
                    .getBlockRenderer()
                    .renderSingleBlock(
                            state,
                            pose,
                            g.bufferSource(),
                            LightTexture.FULL_BRIGHT,
                            OverlayTexture.NO_OVERLAY,
                            ModelData.EMPTY,
                            null);
            pose.translate(0, 1, 0);
        }
        g.flush();
        pose.popPose();
    }

    private void label(GuiGraphics g, String title, int x, int y) {
        g.drawCenteredString(font, title, x, y, 0xffe2efe9);
    }

    private static BlockState[] tent(Theme theme, Display display) {
        var lower =
                ModBlocks.MARKET_TENT
                        .get()
                        .defaultBlockState()
                        .setValue(MarketTentBlock.THEME, theme)
                        .setValue(MarketTentBlock.DISPLAY, display);
        return new BlockState[] {
            lower, lower.setValue(MarketTentBlock.HALF, DoubleBlockHalf.UPPER)
        };
    }

    private static BlockState decoration(Theme theme, Kind kind) {
        return ModBlocks.FESTIVAL_DECORATION
                .get()
                .defaultBlockState()
                .setValue(FestivalDecorationBlock.THEME, theme)
                .setValue(FestivalDecorationBlock.KIND, kind);
    }

    private void furniture(GuiGraphics g) {
        g.fill(12, 31, 228, 326, 0xff1a4045);
        g.fill(233, 31, 417, 326, 0xff1a4045);
        draw(
                g,
                120,
                166,
                140,
                148,
                26,
                ModBlocks.MARKET_STALL
                        .get()
                        .defaultBlockState()
                        .setValue(MarketStallBlock.DISPLAY, Display.PRODUCE));
        draw(g, 325, 162, 105, 148, 19, tent(Theme.MARKET, Display.PRODUCE));
        label(g, "Прилавок лавки", 120, 302);
        label(g, "Ярмарочная палатка", 325, 302);
        var blocks =
                List.of(
                        ModBlocks.MISSION_BOARD,
                        ModBlocks.SCHOOL_DESK,
                        ModBlocks.CHAIR,
                        ModBlocks.PEW);
        String[] titles = {"Доска объявлений", "Школьная парта", "Стул", "Церковная скамья"};
        for (int i = 0; i < 4; i++) {
            int x = 422 + (i % 2) * 114, y = 31 + (i / 2) * 150;
            g.fill(x, y, x + 109, y + 145, 0xff162f39);
            draw(
                    g,
                    x + 54,
                    y + 64,
                    i == 0 ? 93 : 76,
                    i < 2 ? 154 : -26,
                    22,
                    blocks.get(i).get().defaultBlockState());
            label(g, titles[i], x + 54, y + 123);
        }
    }

    private void timber(GuiGraphics g) {
        Block[][] rows = {
            {
                ModBlocks.CHAIR.get(),
                ModBlocks.SCHOOL_DESK.get(),
                ModBlocks.PEW.get(),
                ModBlocks.MARKET_STALL.get()
            },
            {
                ModBlocks.SPRUCE_CHAIR.get(),
                ModBlocks.SPRUCE_SCHOOL_DESK.get(),
                ModBlocks.SPRUCE_PEW.get(),
                ModBlocks.SPRUCE_MARKET_STALL.get()
            },
            {
                ModBlocks.DARK_OAK_CHAIR.get(),
                ModBlocks.DARK_OAK_SCHOOL_DESK.get(),
                ModBlocks.DARK_OAK_PEW.get(),
                ModBlocks.DARK_OAK_MARKET_STALL.get()
            }
        };
        String[] labels = {"Дуб", "Ель", "Тёмный дуб"};
        for (int i = 0; i < rows.length; i++) {
            int y = 79 + 100 * i;
            g.fill(12, y - 48, 645, y + 47, 0xff162f39);
            label(g, labels[i], 61, y - 4);
            for (int j = 0; j < 4; j++) {
                var state = rows[i][j].defaultBlockState();
                if (j == 3)
                    state = state.setValue(MarketStallBlock.DISPLAY, Display.values()[i + 1]);
                draw(g, 169 + 132 * j, y, j == 3 ? 61 : 68, j % 2 == 0 ? -32 : 148, 22, state);
            }
        }
    }

    private void festivals(GuiGraphics g) {
        Theme[] days = {
            Theme.MARKET,
            Theme.SPRING_FAIR,
            Theme.HARVEST,
            Theme.MIDSUMMER,
            Theme.ALL_SOULS,
            Theme.CHRISTMAS,
            Theme.NEW_YEAR,
            Theme.EASTER
        };
        String[] titles = {
            "Рынок",
            "Весенняя ярмарка",
            "Праздник урожая",
            "Солнцеворот",
            "День поминовения",
            "Рождество",
            "Новый год",
            "Пасха"
        };
        for (int i = 0; i < days.length; i++) {
            int x = 12 + i % 4 * 160, y = 31 + i / 4 * 150;
            g.fill(x, y, x + 154, y + 145, 0xff162f39);
            Theme day = days[i];
            boolean market = i < 4 || i == 5;
            if (market)
                draw(g, x + 43, y + 64, 46, 156, 17, tent(day, Display.values()[i % 4 + 1]));
            else draw(g, x + 43, y + 64, 68, 156, 13, decoration(day, Kind.BANNER));
            draw(
                    g,
                    x + 111,
                    y + 86,
                    day == Theme.NEW_YEAR ? 43 : 51,
                    156,
                    22,
                    decoration(day, Kind.PROP));
            if (day != Theme.ALL_SOULS)
                draw(g, x + 110, y + 33, 63, 163, 16, decoration(day, Kind.GARLAND));
            label(g, titles[i], x + 77, y + 126);
        }
    }

    private void details(GuiGraphics g) {
        g.fill(12, 31, 645, 105, 0xff1a4045);
        for (int i = 0; i < TradeSignBlock.TRADES; i++) {
            draw(
                    g,
                    40 + i * 52,
                    68,
                    47,
                    159,
                    16,
                    ModBlocks.TRADE_SIGN
                            .get()
                            .defaultBlockState()
                            .setValue(TradeSignBlock.TRADE, i));
        }
        g.fill(12, 110, 645, 200, 0xff162f39);
        for (int i = 0; i < PosterBlock.ARTS; i++) {
            draw(
                    g,
                    58 + i * 83,
                    155,
                    74,
                    158,
                    16,
                    ModBlocks.POSTER.get().defaultBlockState().setValue(PosterBlock.ART, i));
        }
        draw(g, 574, 154, 77, 161, 13, ModBlocks.MISSION_BOARD.get().defaultBlockState());
        var door = ModBlocks.JAIL_DOOR.get().defaultBlockState();
        draw(g, 65, 265, 51, 155, 14, door, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        draw(g, 185, 265, 79, 153, 27, ModBlocks.MILLSTONE.get().defaultBlockState());
        draw(g, 321, 265, 96, 153, 21, ModBlocks.GRAVESTONE.get().defaultBlockState());
        var line = ModBlocks.WASHING_LINE.get().defaultBlockState();
        draw(g, 451, 265, 102, 158, 12, line.setValue(WashingLineBlock.HUNG, true));
        draw(g, 577, 265, 102, 158, 12, line);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        if (page >= FILES.length) return;
        g.fill(0, 0, width, height, 0xff071c23);
        float s = Math.min(width / 657f, height / 338f);
        g.pose().pushPose();
        g.pose().translate((width - 657 * s) / 2, (height - 338 * s) / 2, 0);
        g.pose().scale(s, s, 1);
        g.drawString(font, "TOWNSFOLK   /   " + TITLES[page], 13, 12, 0xffffda87, false);
        g.drawString(font, "0" + (page + 1) + "  /  04", 600, 12, 0xff90c8bf, false);
        switch (page) {
            case 0 -> furniture(g);
            case 1 -> timber(g);
            case 2 -> festivals(g);
            case 3 -> details(g);
        }
        g.pose().popPose();
    }
}
