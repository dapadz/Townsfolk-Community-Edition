package com.eli.townsfolk.entity.resident;

import com.eli.townsfolk.entity.TownsfolkEntity;
import com.eli.townsfolk.entity.TradeTables;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import com.eli.townsfolk.village.Village;
import com.eli.townsfolk.village.building.Building;
import com.eli.townsfolk.village.building.ProfessionBuildings;
import com.eli.townsfolk.village.economy.Shops;
import com.eli.townsfolk.village.economy.VillageEconomy;
import com.eli.townsfolk.village.logistics.StorageAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.jspecify.annotations.Nullable;

/** Controls the trading screen, stock held at the counter and daily merchant offers. */
public final class ResidentShop {

    private @Nullable MerchantOffers offers;
    private @Nullable Player tradingPlayer;
    private long lastRestockDay = -1L;
    private boolean shopMode;
    private @Nullable MerchantOffers shopOffers;
    private @Nullable Building shopFor;

    /** Reserve stock in the counter before opening offers to a player. */
    public void openShop(TownsfolkEntity folk, ServerPlayer player) {
        Village village = folk.getVillage();
        if (!(folk.level() instanceof ServerLevel level)
                || village == null
                || !folk.getProfession().keepsShop()
                || this.tradingPlayer != null) return;
        Building shop = ProfessionBuildings.workplace(folk);
        if (shop == null || !Shops.isKeeperOf(village, shop, folk)) {
            player.displayClientMessage(
                    Text.t(
                            "text.townsfolk.townsfolkentity.s_has_no_shop_to_sell_from.cbab32",
                            folk.getFolkName()),
                    true);
            return;
        }
        if (shop.shopBusy) {
            player.displayClientMessage(
                    Text.t(
                            "text.townsfolk.townsfolkentity.s_is_serving_somebody_else.6de723",
                            folk.getFolkName()),
                    true);
            return;
        }
        returnCounterStock(folk, level);
        if (!folk.services.counter.isEmpty()) return;
        MerchantOffers offers = new MerchantOffers();
        for (BlockPos chest : StorageAccess.positions(level, shop.containers)) {
            var store = StorageAccess.container(level, chest);
            if (store == null || chest.distSqr(player.blockPosition()) > 36) continue;
            for (int slot = 0;
                    slot < store.getContainerSize()
                            && offers.size() < folk.services.counter.getContainerSize();
                    slot++) {
                ItemStack stock = store.getItem(slot);
                if (!VillageEconomy.saleStock(stock)) continue;
                int available =
                        Math.min(
                                stock.getCount(),
                                village.economy.forSale(level, shop, chest, stock));
                if (available == 0) continue;
                int unit = VillageEconomy.price(stock, 1, available);
                int lot = Math.min(available, Math.max(1, (100 + unit - 1) / unit));
                int emeralds = Math.clamp((unit * lot + 99) / 100, 1, 64);
                int uses = available / lot;
                ItemStack escrow = store.removeItem(slot, uses * lot);
                store.setChanged();
                folk.services.counter.setItem(offers.size(), escrow);
                offers.add(
                        new MerchantOffer(
                                new ItemCost(Items.EMERALD, emeralds),
                                escrow.copyWithCount(lot),
                                uses,
                                1,
                                0));
            }
        }
        if (offers.isEmpty()) {
            player.displayClientMessage(Text.t("village.economy.counter_empty"), true);
            return;
        }
        folk.services.counterPlace = shop.framePos;
        this.shopMode = true;
        this.shopOffers = offers;
        this.shopFor = shop;
        shop.shopBusy = true;
        village.contentsChanged();
        folk.setTradingPlayer(player);
        folk.openTradingScreen(
                player,
                Text.t(
                        "text.townsfolk.townsfolkentity.s_s_s.b992f6",
                        folk.getFolkName(),
                        this.shopName(folk)),
                0);
    }

    /** Keep any overflow in escrow when neither storage nor the keeper can accept it. */
    public void returnCounterStock(TownsfolkEntity folk, ServerLevel level) {
        if (folk.services.counter.isEmpty()) {
            folk.services.counterPlace = null;
            return;
        }
        Village village = folk.getVillage();
        Building shop =
                village != null && folk.services.counterPlace != null
                        ? village.buildings.get(folk.services.counterPlace.asLong())
                        : null;
        for (int i = 0; i < folk.services.counter.getContainerSize(); i++) {
            ItemStack stock = folk.services.counter.getItem(i);
            if (stock.isEmpty()) continue;
            ItemStack rest =
                    shop == null ? stock : StorageAccess.put(level, shop.containers, stock);
            if (!rest.isEmpty()) rest = folk.addToInventory(rest);
            folk.services.counter.setItem(i, rest);
        }
        if (village != null) village.contentsChanged();
        if (folk.services.counter.isEmpty()) folk.services.counterPlace = null;
    }

    public void closeCounter(TownsfolkEntity folk) {
        Player tradingPlayer = this.tradingPlayer;
        if (tradingPlayer != null) {
            folk.setTradingPlayer(null);
            tradingPlayer.closeContainer();
        }
    }

    private Component shopName(TownsfolkEntity folk) {
        return switch (folk.getProfession()) {
            case BLACKSMITH -> Text.t("text.townsfolk.townsfolkentity.forge.52b736");
            case ARTIST -> Text.t("text.townsfolk.townsfolkentity.workshop.e17a11");
            case CHEF -> Text.t("text.townsfolk.townsfolkentity.kitchen.2f56c0");
            case BUTCHER -> Text.t("text.townsfolk.townsfolkentity.butcher_s_shop.b6425b");
            case TAVERN_KEEPER -> Text.t("text.townsfolk.townsfolkentity.bar.62cdb7");
            default -> Text.t("text.townsfolk.townsfolkentity.shop.5042d1");
        };
    }

    public void setTradingPlayer(TownsfolkEntity folk, @Nullable Player tradingPlayer) {
        this.tradingPlayer = tradingPlayer;
        if (tradingPlayer == null) {
            if (this.shopFor != null) {
                this.shopFor.shopBusy = false;
            }

            if (folk.level() instanceof ServerLevel level) this.returnCounterStock(folk, level);
            this.shopMode = false;
            this.shopOffers = null;
            this.shopFor = null;
        }
    }

    public @Nullable Player getTradingPlayer() {
        return this.tradingPlayer;
    }

    public MerchantOffers getOffers(TownsfolkEntity folk) {
        if (this.shopMode && this.shopOffers != null) {
            return this.shopOffers;
        }

        if (folk.level() instanceof ServerLevel) {
            long lastRestockDay = Calendar.day(folk.level());
            if (this.offers == null || lastRestockDay != this.lastRestockDay) {
                this.offers = TradeTables.build(folk);
                this.lastRestockDay = lastRestockDay;
            }
        }

        if (this.offers == null) {
            this.offers = new MerchantOffers();
        }

        return this.offers;
    }

    public void overrideOffers(MerchantOffers offers) {
        this.offers = offers;
    }

    public void notifyTrade(TownsfolkEntity folk, MerchantOffer merchantOffer) {
        merchantOffer.increaseUses();
        folk.addXp(4);
        folk.addHappiness(1);
        if (this.shopMode && this.shopFor != null && folk.level() instanceof ServerLevel level) {
            int slot = this.shopOffers.indexOf(merchantOffer);
            ItemStack result = merchantOffer.getResult();
            if (slot < 0 || slot >= folk.services.counter.getContainerSize()) return;
            ItemStack escrow = folk.services.counter.getItem(slot);
            if (!ItemStack.isSameItemSameComponents(result, escrow)
                    || escrow.getCount() < result.getCount()) {
                merchantOffer.setToOutOfStock();
                return;
            }
            folk.services.counter.removeItem(slot, result.getCount());
            int paid = merchantOffer.getCostA().getCount() * 100;
            Village village = folk.getVillage();
            if (village != null) {
                String buyer =
                        this.tradingPlayer == null ? "" : this.tradingPlayer.getName().getString();
                village.economy.playerPurchase(level, folk, buyer, result, paid);
                village.contentsChanged();
            } else folk.earn(paid);

            folk.playSound(SoundEvents.VILLAGER_TRADE, 1.0F, 1.0F);
        } else {
            if (merchantOffer.getCostA().is(Items.EMERALD)) {
                Village town = folk.getVillage();
                if (town != null) {
                    town.emeraldsEarned = town.emeraldsEarned + merchantOffer.getCostA().getCount();
                }
            }

            folk.playSound(SoundEvents.VILLAGER_TRADE, 1.0F, 1.0F);
        }
    }

    /** Write the original flat keys so older worlds retain their data. */
    public void save(TownsfolkEntity folk, CompoundTag tag) {
        tag.putLong("RestockDay", this.lastRestockDay);

        if (this.offers != null) {
            MerchantOffers.CODEC
                    .encodeStart(
                            folk.registryAccess().createSerializationContext(NbtOps.INSTANCE),
                            this.offers)
                    .resultOrPartial(text -> {})
                    .ifPresent(element -> tag.put("Offers", element));
        }
    }

    public void load(TownsfolkEntity folk, CompoundTag tag) {
        this.lastRestockDay = tag.contains("RestockDay") ? tag.getLong("RestockDay") : -1L;

        if (tag.contains("Offers")) {
            MerchantOffers.CODEC
                    .parse(
                            folk.registryAccess().createSerializationContext(NbtOps.INSTANCE),
                            tag.get("Offers"))
                    .resultOrPartial(text -> {})
                    .ifPresent(offers -> this.offers = offers);
        }
    }

    public boolean serving() {
        return shopMode;
    }

    public void resetOffers() {
        offers = null;
    }
}
