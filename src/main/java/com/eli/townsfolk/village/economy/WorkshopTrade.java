package com.eli.townsfolk.village.economy;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.book.BookAccounts;
import com.eli.townsfolk.village.economy.VillageEconomy.Purpose;
import com.eli.townsfolk.village.farming.AgriculturalDemand;
import com.eli.townsfolk.village.farming.AnimalCare;
import com.eli.townsfolk.village.farming.Dairy;
import com.eli.townsfolk.village.farming.FarmGoods;
import com.eli.townsfolk.village.farming.Husbandry;
import com.eli.townsfolk.village.farming.Orchard;
import com.eli.townsfolk.village.farming.PenSettings;
import com.eli.townsfolk.village.farming.RiceProcessing;
import com.eli.townsfolk.village.food.DrinkProduction;
import com.eli.townsfolk.village.food.KitchenRecipes;
import com.eli.townsfolk.village.logistics.WorkSupplies;
import com.eli.townsfolk.village.production.IndustryRecipes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Checks material demand and settles player supply sales and artisan repairs. */
final class WorkshopTrade {
    private final Village village;
    private final VillageEconomy economy;

    WorkshopTrade(Village village, VillageEconomy economy) {
        this.village = village;
        this.economy = economy;
    }

    static boolean wantsPlayerSupply(Profession profession, ItemStack goods) {
        if (goods.isEmpty() || goods.is(Items.EMERALD)) return false;
        return switch (profession) {
            case FARMER ->
                    FarmGoods.fieldSeed(goods) || goods.is(Items.CARROT) || goods.is(Items.POTATO);
            case TAMER ->
                    goods.is(ItemTags.WOLF_FOOD)
                            || goods.is(ItemTags.CAT_FOOD)
                            || goods.is(ItemTags.PARROT_FOOD);
            case POULTRY_KEEPER,
                    CATTLE_KEEPER,
                    SHEPHERD,
                    SWINEHERD,
                    RABBIT_KEEPER,
                    GOATHERD,
                    GROOM ->
                    Husbandry.acceptsFood(profession.workplace, goods)
                            || goods.is(Items.BUCKET) && PenSettings.dairy(profession.workplace)
                            || goods.is(Items.WATER_BUCKET) && AnimalCare.available();
            case CHEF ->
                    KitchenRecipes.ingredient(goods)
                            || RiceProcessing.rice(goods)
                            || goods.is(Items.BOWL)
                            || TradeTables.isRawCookable(goods)
                            || goods.is(Items.WHEAT)
                            || goods.is(Items.EGG)
                            || goods.is(Items.SUGAR)
                            || goods.is(Items.PUMPKIN)
                            || goods.is(ModItems.FLOUR.get());
            case BAKER ->
                    Orchard.fruit(goods)
                            || AgriculturalDemand.flour(goods)
                            || goods.is(Items.PUMPKIN)
                            || goods.is(Items.EGG)
                            || goods.is(Items.SUGAR)
                            || goods.is(Items.WHEAT)
                            || goods.is(Items.COCOA_BEANS)
                            || goods.is(Items.COAL)
                            || goods.is(Items.CHARCOAL);
            case VINE_GROWER -> DrinkProduction.grapeSeed(goods);
            case WINEMAKER ->
                    goods.is(Items.APPLE)
                            || DrinkProduction.grapes(goods)
                            || DrinkProduction.juice(goods)
                            || goods.is(Items.SUGAR)
                            || goods.is(Items.GLASS_BOTTLE)
                            || DrinkProduction.vessel(goods);
            case BREWER ->
                    goods.is(ModItems.HOP_SEEDS.get())
                            || DrinkProduction.hops(goods)
                            || goods.is(Items.WHEAT)
                            || FarmGoods.feedGrain(goods)
                            || DrinkProduction.vessel(goods)
                            || AgriculturalDemand.id(goods).equals("farm_and_charm:yeast")
                            || AgriculturalDemand.id(goods).equals("brewery:dried_barley");
            case GARDENER ->
                    goods.is(ModItems.FLOWER_SEEDS.get()) || goods.is(ItemTags.SMALL_FLOWERS);
            case ARTIST ->
                    goods.getItem() instanceof DyeItem
                            || goods.is(ItemTags.WOOL)
                            || goods.is(Items.STICK)
                            || goods.is(Items.LEATHER);
            case TAVERN_KEEPER ->
                    DrinkProduction.alcohol(goods)
                            || DrinkProduction.softDrink(goods)
                            || TradeTables.isEdible(goods);
            case MILLER ->
                    RiceProcessing.panicle(goods)
                            || FarmGoods.feedGrain(goods)
                            || goods.is(Items.CARROT)
                            || goods.is(Items.COAL)
                            || goods.is(Items.CHARCOAL);
            case CHEESEMAKER -> Dairy.ingredient(goods);
            case DAIRYMAN -> goods.is(Items.BUCKET);
            case SHOPKEEPER -> VillageEconomy.saleStock(goods);
            default ->
                    IndustryRecipes.forProfession(profession).stream()
                            .flatMap(recipe -> recipe.inputs().stream())
                            .anyMatch(input -> input.matches().test(goods));
        };
    }

    void buyFromPlayer(ServerLevel level, TownsfolkEntity buyer, Player player, ItemStack offered) {
        if (buyer.getVillage() != village || !wantsPlayerSupply(buyer.getProfession(), offered))
            return;
        int local =
                WorkSupplies.count(buyer.inventory, s -> s.is(offered.getItem()))
                        + WorkSupplies.count(buyer.services.supplies, s -> s.is(offered.getItem()));
        int unit = Math.max(1, Economy.base(offered));
        int quantity =
                Math.min(
                        offered.getCount(), Math.min(32 - local, economy.workBudget(buyer) / unit));
        while (quantity > 0 && !WorkSupplies.room(buyer.inventory, offered.copyWithCount(quantity)))
            quantity--;
        int paid = quantity * unit / 100;
        if (paid <= 0) {
            player.displayClientMessage(Text.t("village.economy.supply_offer_unfunded"), true);
            return;
        }
        quantity = Math.min(quantity, (paid * 100 + unit - 1) / unit);
        if (!WorkSupplies.room(
                buyer.inventory,
                economy.purchaseBasis(offered.copyWithCount(quantity), paid * 100))) return;
        if (economy.payForWork(buyer, paid * 100) != paid * 100) return;
        ItemStack cargo = offered.split(quantity);
        economy.closeWeek(level);
        economy.acquired(buyer, cargo, paid * 100);
        buyer.addToInventory(cargo);
        ItemStack change = new ItemStack(Items.EMERALD, paid);
        if (!player.getInventory().add(change)) player.drop(change, false);
        economy.record(
                level,
                buyer.getFolkName(),
                player.getName().getString(),
                cargo,
                paid * 100,
                Purpose.WORK);
        player.displayClientMessage(
                Text.t("village.economy.supply_sold", quantity, cargo.getHoverName(), paid), true);
    }

    boolean repair(
            ServerLevel level,
            TownsfolkEntity customer,
            TownsfolkEntity artisan,
            ItemStack tool,
            boolean municipal) {
        var material = IndustryRecipes.repairMaterial(tool);
        if (material == null
                || !IndustryRecipes.worn(tool)
                || customer == artisan
                || WorkSupplies.count(artisan.services.supplies, material) == 0) return false;
        int price = IndustryRecipes.repairPrice(tool);
        if ((municipal ? economy.publicCash(level) : VillageEconomy.cash(customer)) < price)
            return false;
        int paid =
                municipal
                        ? village.withdraw(level, price, BookAccounts.Flow.REPAIR, false)
                        : customer.spend(price);
        if (paid != price) {
            if (!municipal) customer.credit(paid);
            return false;
        }
        economy.closeWeek(level);
        economy.useForWork(artisan, WorkSupplies.take(artisan.services.supplies, material, 1));
        tool.setDamageValue(
                Math.max(0, tool.getDamageValue() - Math.max(1, tool.getMaxDamage() / 2)));
        if (!municipal) economy.workingExpense(customer, paid);
        artisan.earn(paid);
        economy.record(
                level,
                municipal ? village.name : customer.getFolkName(),
                artisan.getFolkName(),
                tool.copyWithCount(1),
                paid,
                municipal ? Purpose.PUBLIC : Purpose.WORK);
        return true;
    }
}
