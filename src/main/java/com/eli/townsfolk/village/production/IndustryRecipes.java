package com.eli.townsfolk.village.production;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.village.economy.Economy;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import java.util.List;
import java.util.Map;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Maps workshop materials to production choices for industrial professions. */
public final class IndustryRecipes {
    public record Recipe(Item item, int count, List<WorkSupplies.Input> inputs) {
        Recipe(Item item, int count, WorkSupplies.Input... inputs) {
            this(item, count, List.of(inputs));
        }
    }

    private IndustryRecipes() {}

    private static final WorkSupplies.Input FUEL =
            new WorkSupplies.Input(s -> s.is(Items.COAL) || s.is(Items.CHARCOAL), 1);

    // Registry-backed items are resolved on the logical server, after registration.
    private static final class Catalog {
        static final Map<Profession, List<Recipe>> ALL =
                Map.of(
                        Profession.BLACKSMITH,
                                List.of(
                                        new Recipe(
                                                Items.IRON_INGOT,
                                                4,
                                                WorkSupplies.Input.of(Items.RAW_IRON, 4),
                                                FUEL),
                                        new Recipe(
                                                Items.COPPER_INGOT,
                                                4,
                                                WorkSupplies.Input.of(Items.RAW_COPPER, 4),
                                                FUEL),
                                        new Recipe(
                                                Items.GOLD_INGOT,
                                                4,
                                                WorkSupplies.Input.of(Items.RAW_GOLD, 4),
                                                FUEL)),
                        Profession.TOOLMAKER,
                                List.of(
                                        handled(Items.STONE_PICKAXE, Items.COBBLESTONE, 3),
                                        handled(Items.STONE_AXE, Items.COBBLESTONE, 3),
                                        handled(Items.STONE_HOE, Items.COBBLESTONE, 2),
                                        handled(Items.STONE_SHOVEL, Items.COBBLESTONE, 1),
                                        handled(Items.IRON_PICKAXE, Items.IRON_INGOT, 3),
                                        handled(Items.IRON_AXE, Items.IRON_INGOT, 3),
                                        handled(Items.IRON_HOE, Items.IRON_INGOT, 2),
                                        handled(Items.IRON_SHOVEL, Items.IRON_INGOT, 1),
                                        handled(Items.FISHING_ROD, Items.STRING, 2),
                                        iron(Items.SHEARS, 2),
                                        iron(Items.BUCKET, 3),
                                        new Recipe(
                                                Items.STICK,
                                                8,
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 1)),
                                        new Recipe(
                                                Items.BOWL,
                                                4,
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 1)),
                                        new Recipe(
                                                ModItems.FLUTE.get(),
                                                1,
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 1)),
                                        new Recipe(
                                                ModItems.HOLY_SYMBOL.get(),
                                                1,
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 1)),
                                        new Recipe(
                                                Items.LEAD,
                                                2,
                                                WorkSupplies.Input.of(Items.STRING, 4),
                                                WorkSupplies.Input.of(Items.SLIME_BALL, 1)),
                                        new Recipe(
                                                ModItems.MILLSTONE.get(),
                                                1,
                                                WorkSupplies.Input.of(Items.COBBLESTONE, 6),
                                                WorkSupplies.Input.of(Items.IRON_INGOT, 1)),
                                        new Recipe(
                                                ModItems.SCHOOL_DESK.get(),
                                                1,
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 2))),
                        Profession.ARMORER,
                                List.of(
                                        handled(Items.STONE_SWORD, Items.COBBLESTONE, 2),
                                        handled(Items.IRON_SWORD, Items.IRON_INGOT, 2),
                                        handled(ModItems.SPEAR.get(), Items.IRON_INGOT, 2),
                                        new Recipe(
                                                Items.BOW,
                                                1,
                                                WorkSupplies.Input.of(Items.STRING, 3),
                                                new WorkSupplies.Input(
                                                        s ->
                                                                s.is(ItemTags.LOGS)
                                                                        || s.is(ItemTags.PLANKS),
                                                        1)),
                                        new Recipe(
                                                Items.SHIELD,
                                                1,
                                                WorkSupplies.Input.of(Items.IRON_INGOT, 1),
                                                new WorkSupplies.Input(
                                                        s -> s.is(ItemTags.LOGS), 2)),
                                        new Recipe(
                                                Items.ARROW,
                                                4,
                                                WorkSupplies.Input.of(Items.FLINT, 1),
                                                WorkSupplies.Input.of(Items.FEATHER, 1),
                                                WorkSupplies.Input.of(Items.STICK, 1)),
                                        iron(Items.IRON_HELMET, 5),
                                        iron(Items.IRON_CHESTPLATE, 8),
                                        iron(Items.IRON_LEGGINGS, 7),
                                        iron(Items.IRON_BOOTS, 4),
                                        leather(Items.LEATHER_HELMET, 5),
                                        leather(Items.LEATHER_CHESTPLATE, 8),
                                        leather(Items.LEATHER_LEGGINGS, 7),
                                        leather(Items.LEATHER_BOOTS, 4)));
    }

    private static Recipe handled(Item item, Item material, int count) {
        return new Recipe(
                item,
                1,
                WorkSupplies.Input.of(material, count),
                new WorkSupplies.Input(s -> s.is(ItemTags.LOGS) || s.is(ItemTags.PLANKS), 1));
    }

    private static Recipe iron(Item item, int count) {
        return new Recipe(item, 1, WorkSupplies.Input.of(Items.IRON_INGOT, count));
    }

    private static Recipe leather(Item item, int count) {
        return new Recipe(item, 1, WorkSupplies.Input.of(Items.LEATHER, count));
    }

    public static List<Recipe> forProfession(Profession profession) {
        return Catalog.ALL.getOrDefault(profession, List.of());
    }

    public static boolean makes(Profession profession, ItemStack stack) {
        return forProfession(profession).stream().anyMatch(recipe -> stack.is(recipe.item()));
    }

    public static java.util.function.Predicate<ItemStack> repairMaterial(ItemStack item) {
        for (var recipes : Catalog.ALL.values()) {
            for (Recipe recipe : recipes) {
                if (item.is(recipe.item()) && !recipe.inputs().isEmpty())
                    return recipe.inputs().getFirst().matches();
            }
        }
        return null;
    }

    public static int repairPrice(ItemStack item) {
        return Math.max(12, Economy.base(item) * 55 / 100);
    }

    public static boolean worn(ItemStack stack) {
        return !stack.isEmpty()
                && stack.isDamageableItem()
                && stack.getDamageValue() * 4 >= stack.getMaxDamage() * 3;
    }
}
