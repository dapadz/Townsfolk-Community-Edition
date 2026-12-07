package com.eli.townsfolk.client;

import com.eli.townsfolk.Townsfolk;
import com.eli.townsfolk.entity.Thought;
import com.eli.townsfolk.entity.ToolKind;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.ai.WorkGoals;
import com.eli.townsfolk.village.work.WorkState;
import java.util.EnumMap;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import org.jspecify.annotations.Nullable;

/** The same symbol identifies a need in the world, under the crosshair and on the resident card. */
@EventBusSubscriber(modid = "townsfolk", value = Dist.CLIENT)
public record ThoughtBubble(ResourceLocation texture, Component caption) {
    private static final EnumMap<Thought, ThoughtBubble> THOUGHTS = new EnumMap<>(Thought.class);
    private static final EnumMap<ToolKind, ThoughtBubble> TOOLS = new EnumMap<>(ToolKind.class);

    static {
        for (var thought : Thought.values()) {
            if (thought != Thought.NONE) THOUGHTS.put(thought, new ThoughtBubble(thought.key));
        }
        for (var tool : ToolKind.values()) {
            if (tool != ToolKind.NONE)
                TOOLS.put(tool, new ThoughtBubble("tool_" + tool.name().toLowerCase(Locale.ROOT)));
        }
    }

    private ThoughtBubble(String key) {
        this(
                Townsfolk.id("textures/entity/thought/" + key + ".png"),
                Component.translatable("village.thought." + key));
    }

    public static @Nullable ThoughtBubble of(TownsfolkEntity resident) {
        var thought = resident.getThought();
        if (thought == Thought.NEEDS_TOOL) {
            var tool = WorkGoals.toolFor(resident.getProfession());
            if (tool != ToolKind.NONE) return TOOLS.get(tool);
        }
        return THOUGHTS.get(thought);
    }

    public Component label(TownsfolkEntity resident) {
        var thought = resident.getThought();
        if (thought == Thought.NO_WORKPLACE && resident.getProfession().workplace != null)
            return Component.translatable(
                    "village.thought.workplace", resident.getProfession().workplace.displayName);
        if (thought == Thought.NO_WORK) {
            // Idle workers may actually be waiting for seed, materials or a free workstation.
            var status = resident.getWorkStatus();
            return switch (WorkState.message(status)) {
                case SUPPLIES, BUSY, SEARCH, EXHAUSTED, DANGER -> status;
                default -> caption;
            };
        }
        return caption;
    }

    public void draw(GuiGraphics g, int x, int y) {
        g.blit(texture, x, y, 18, 18, 0, 0, 24, 24, 24, 24);
    }

    @SubscribeEvent
    public static void onAim(RenderGuiEvent.Post event) {
        var client = Minecraft.getInstance();
        if (client.screen != null
                || client.options.hideGui
                || !(client.crosshairPickEntity instanceof TownsfolkEntity resident)
                || resident.isInvisible()
                || resident.isSleeping()) return;
        var bubble = of(resident);
        if (bubble == null) return;
        var g = event.getGuiGraphics();
        var lines = client.font.split(bubble.label(resident), Math.min(220, g.guiWidth() - 40));
        int width = lines.stream().mapToInt(client.font::width).max().orElse(0) + 29;
        int height = Math.max(20, lines.size() * 10 + 6);
        int x = (g.guiWidth() - width) / 2, y = g.guiHeight() / 2 + 15;
        g.fill(x, y, x + width, y + height, 0xe00a1a21);
        bubble.draw(g, x + 2, y + (height - 18) / 2);
        int lineY = y + (height - lines.size() * 10) / 2 + 1;
        for (var line : lines) {
            g.drawString(client.font, line, x + 23, lineY, 0xffffedbb, false);
            lineY += 10;
        }
    }
}
