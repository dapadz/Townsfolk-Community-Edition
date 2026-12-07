package com.eli.townsfolk.entity;

import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Groups usable tools by the work they support. */
public enum ToolKind {
    NONE(
            () -> null,
            () -> null,
            () -> null,
            Text.t("text.townsfolk.toolkind.nothing.0feca7"),
            false),
    HOE(
            () -> Items.WOODEN_HOE,
            () -> Items.STONE_HOE,
            () -> Items.IRON_HOE,
            Text.t("text.townsfolk.toolkind.hoe.f0b5bc"),
            true),
    AXE(
            () -> Items.WOODEN_AXE,
            () -> Items.STONE_AXE,
            () -> Items.IRON_AXE,
            Text.t("text.townsfolk.toolkind.axe.237b50"),
            true),
    PICKAXE(
            () -> Items.WOODEN_PICKAXE,
            () -> Items.STONE_PICKAXE,
            () -> Items.IRON_PICKAXE,
            Text.t("text.townsfolk.toolkind.pickaxe.d09c5c"),
            true),
    SWORD(
            () -> Items.WOODEN_SWORD,
            () -> Items.STONE_SWORD,
            () -> Items.IRON_SWORD,
            Text.t("text.townsfolk.toolkind.knife.6e3261"),
            true),
    ROD(
            () -> Items.FISHING_ROD,
            () -> Items.FISHING_ROD,
            () -> Items.FISHING_ROD,
            Text.t("text.townsfolk.toolkind.fishing_rod.42b65a"),
            false),
    SHEARS(
            () -> Items.SHEARS,
            () -> Items.SHEARS,
            () -> Items.SHEARS,
            Text.t("text.townsfolk.toolkind.shears.fdbdcd"),
            false),
    FLUTE(
            () -> ModItems.FLUTE.get(),
            () -> ModItems.FLUTE.get(),
            () -> ModItems.FLUTE.get(),
            Text.t("text.townsfolk.toolkind.flute.ba6665"),
            false),
    CROSS(
            () -> ModItems.HOLY_SYMBOL.get(),
            () -> ModItems.HOLY_SYMBOL.get(),
            () -> ModItems.HOLY_SYMBOL.get(),
            Text.t("text.townsfolk.toolkind.wooden_cross.27c9ad"),
            false),
    LEAD(
            () -> Items.LEAD,
            () -> Items.LEAD,
            () -> Items.LEAD,
            Text.t("text.townsfolk.toolkind.lead.8cb33b"),
            false);

    private final Supplier<Item> woodItem;
    private final Supplier<Item> stoneItem;
    private final Supplier<Item> ironItem;
    public final Component displayName;
    public final boolean hasStoneTier;

    ToolKind(
            Supplier<Item> woodItem,
            Supplier<Item> stoneItem,
            Supplier<Item> ironItem,
            Component displayName,
            boolean hasStoneTier) {
        this.woodItem = woodItem;
        this.stoneItem = stoneItem;
        this.ironItem = ironItem;
        this.displayName = displayName;
        this.hasStoneTier = hasStoneTier;
    }

    public Item wood() {
        return this.woodItem.get();
    }

    public Item stone() {
        return this.stoneItem.get();
    }

    public Item iron() {
        return this.ironItem.get();
    }

    public boolean matches(ItemStack stack) {
        if (this != NONE && !stack.isEmpty()) {
            Item item = stack.getItem();
            if (item != this.wood() && item != this.stone() && item != this.iron()) {
                return switch (this) {
                    case HOE ->
                            item == Items.GOLDEN_HOE
                                    || item == Items.DIAMOND_HOE
                                    || item == Items.NETHERITE_HOE;
                    case AXE ->
                            item == Items.GOLDEN_AXE
                                    || item == Items.DIAMOND_AXE
                                    || item == Items.NETHERITE_AXE;
                    case PICKAXE ->
                            item == Items.GOLDEN_PICKAXE
                                    || item == Items.DIAMOND_PICKAXE
                                    || item == Items.NETHERITE_PICKAXE;
                    case SWORD ->
                            item == Items.GOLDEN_SWORD
                                    || item == Items.DIAMOND_SWORD
                                    || item == Items.NETHERITE_SWORD;
                    default -> false;
                };
            } else {
                return true;
            }
        } else {
            return false;
        }
    }
}
