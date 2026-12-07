package com.eli.townsfolk.village.community;

import com.eli.townsfolk.entity.Profession;
import com.eli.townsfolk.item.ModItems;
import com.eli.townsfolk.text.Text;
import com.eli.townsfolk.village.Calendar;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Identifies goods that can be supplied for village celebrations. */
public final class FestivalGoods {
    public static final int STALL_STOCK = 16;

    private FestivalGoods() {}

    public static List<FestivalGoods.Good> forFestival(Calendar.Festival festival) {
        return switch (festival) {
            case NEW_YEAR ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.TOFFEE_APPLE.get(),
                                    Profession.CHEF,
                                    45,
                                    Text.t("text.townsfolk.festivalgoods.toffee_apples.5ea63c")),
                            new FestivalGoods.Good(
                                    ModItems.LUCKY_HORSESHOE.get(),
                                    Profession.BLACKSMITH,
                                    160,
                                    Text.t(
                                            "text.townsfolk.festivalgoods.lucky_horseshoes.7a7de4")));
            case EASTER ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.HOT_CROSS_BUN.get(),
                                    Profession.CHEF,
                                    50,
                                    Text.t("text.townsfolk.festivalgoods.hot_cross_buns.bccd8d")),
                            new FestivalGoods.Good(
                                    ModItems.PAINTED_EGG.get(),
                                    Profession.ARTIST,
                                    110,
                                    Text.t("text.townsfolk.festivalgoods.painted_eggs.0c1edf")));
            case SPRING_FAIR ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.HONEY_CAKE.get(),
                                    Profession.CHEF,
                                    55,
                                    Text.t("text.townsfolk.festivalgoods.honey_cakes.c903c1")),
                            new FestivalGoods.Good(
                                    ModItems.FLOWER_GARLAND.get(),
                                    Profession.ARTIST,
                                    120,
                                    Text.t("text.townsfolk.festivalgoods.flower_garlands.37652a")));
            case MIDSUMMER ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.MIDSUMMER_PUNCH.get(),
                                    Profession.TAVERN_KEEPER,
                                    60,
                                    Text.t("text.townsfolk.festivalgoods.midsummer_punch.74b6d5")),
                            new FestivalGoods.Good(
                                    ModItems.SUN_CHARM.get(),
                                    Profession.ARTIST,
                                    130,
                                    Text.t("text.townsfolk.festivalgoods.sun_charms.8d27c2")));
            case HARVEST ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.HARVEST_LOAF.get(),
                                    Profession.CHEF,
                                    60,
                                    Text.t("text.townsfolk.festivalgoods.harvest_loaves.1ab05d")),
                            new FestivalGoods.Good(
                                    ModItems.CORN_DOLLY.get(),
                                    Profession.ARTIST,
                                    115,
                                    Text.t("text.townsfolk.festivalgoods.corn_dollies.36c5b5")));
            case ALL_SOULS ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.SOUL_CAKE.get(),
                                    Profession.CHEF,
                                    45,
                                    Text.t("text.townsfolk.festivalgoods.soul_cakes.ee0d42")),
                            new FestivalGoods.Good(
                                    ModItems.REMEMBRANCE_CANDLE.get(),
                                    Profession.ARTIST,
                                    100,
                                    Text.t(
                                            "text.townsfolk.festivalgoods.remembrance_candles.0bc1b7")));
            case CHRISTMAS ->
                    List.of(
                            new FestivalGoods.Good(
                                    ModItems.MINCE_PIE.get(),
                                    Profession.CHEF,
                                    55,
                                    Text.t("text.townsfolk.festivalgoods.mince_pies.f5da61")),
                            new FestivalGoods.Good(
                                    ModItems.MULLED_WINE.get(),
                                    Profession.TAVERN_KEEPER,
                                    65,
                                    Text.t("text.townsfolk.festivalgoods.mulled_wine.4a0c1d")),
                            new FestivalGoods.Good(
                                    ModItems.ROAST_GOOSE.get(),
                                    Profession.BUTCHER,
                                    140,
                                    Text.t("text.townsfolk.festivalgoods.roast_goose.8247a5")),
                            new FestivalGoods.Good(
                                    ModItems.CHRISTMAS_BAUBLE.get(),
                                    Profession.ARTIST,
                                    125,
                                    Text.t("text.townsfolk.festivalgoods.baubles.0c8de2")));
        };
    }

    public static List<FestivalGoods.Good> all() {
        ArrayList<FestivalGoods.Good> list = new ArrayList<>();

        for (Calendar.Festival festival : Calendar.Festival.values()) {
            for (FestivalGoods.Good good : forFestival(festival)) {
                if (!list.contains(good)) {
                    list.add(good);
                }
            }
        }

        return list;
    }

    public static boolean isGoodOf(Profession profession, ItemStack stack) {
        for (FestivalGoods.Good good : all()) {
            if (good.maker() == profession && stack.is(good.item())) {
                return true;
            }
        }

        return false;
    }

    public static boolean isFestival(ItemStack stack) {
        for (FestivalGoods.Good good : all()) {
            if (stack.is(good.item())) {
                return true;
            }
        }

        return false;
    }

    public record Good(Item item, Profession maker, int price, Component name) {}
}
